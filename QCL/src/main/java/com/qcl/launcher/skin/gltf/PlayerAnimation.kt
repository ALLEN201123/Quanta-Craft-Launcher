package com.qcl.launcher.skin.gltf

import kotlin.math.cos
import kotlin.math.sin

/**
 * ★ 1.6.6：玩家动画基类 —— **照 FCL `com.mio.skin.PlayerAnimation`**。
 *
 * <p>FCL 的语义：{@code animate()} 以当前 progress 计算姿态，随后 progress 累加 delta。
 * 动画实例无状态可复用（仅 progress 递增）。
 */
abstract class PlayerAnimation {

    /** 播放速度倍率。 */
    var speed = 1f

    /** 累计进度（秒，已乘 speed）。公式里的 {@code progress} 都是它。 */
    var progress = 0f

    /** 动画内容超出静态取景时相机的额外后拉距离（模型像素），0 为沿用默认取景。 */
    open val cameraPullback = 0f

    fun update(pose: GltfPose, deltaTime: Float) {
        val delta = deltaTime * speed
        animate(pose, delta)
        progress += delta
    }

    protected abstract fun animate(pose: GltfPose, delta: Float)

    companion object {
        const val PI: Float = Math.PI.toFloat()
    }
}

/**
 * ★★★★★ 1.6.6：骨骼姿态写入器 —— **正确处理 FCL 平级模型 → glTF 层级模型**。
 *
 * <h2>为什么之前手臂乱飞 / 人和腿分离</h2>
 * <b>FCL 的 PlayerModel 是「平级」的</b>：每个部件（head/body/arm/leg/cape）
 * 各自持有 {@code posX/Y/Z} 与 {@code rotationX/Y/Z}，渲染时
 * {@code drawPart()} 直接用
 * {@code wrapper × T(pos) × Rx × Ry × Rz × T(pivot) × T(meshOffset)}
 * 独立算矩阵 —— **部件之间没有父子继承**。所以 FCL 里写
 * {@code body.rotationX = 0.45} 只让躯干转，头和手臂完全不受影响。
 *
 * <p><b>QCL 的 glTF 是有层级的</b>（读 classic-player.gltf 确认）：
 * <pre>
 *   Orbit
 *     ├── Body  →  ├── Head
 *     │            ├── Right_Arm
 *     │            ├── Left_Arm
 *     │            └── Cape
 *     ├── Right_Leg   ← 腿是 Body 的兄弟
 *     └── Left_Leg
 * </pre>
 * 直接把 FCL 的绝对角度写到这些节点上，父节点的旋转会**再叠加**到子节点上：
 * Body 转 0.45，Head/Arms/Cape 跟着再转 0.45 ⇒ 手臂飞上天、人散架。
 *
 * <h2>本类的做法</h2>
 * 动画代码照 FCL 一行不改地写**绝对姿态**（跟 FCL 语义一致），
 * 由 {@link #apply} 统一换算成 glTF 的**局部姿态**：
 * <pre>
 *   localRot  = inverse(parentAbsRot) × absRot
 *   localPos  = inverse(parentAbsRot) × (absPosDelta - parentAbsPosDelta)
 * </pre>
 * 其中 {@code absPosDelta = FCL的pos - FCL的base}（各部件静止时的绝对坐标）。
 * 这样既能原样照抄 FCL 公式，又能在层级模型上得到同样的观感。
 *
 * <h2>单位</h2>
 * FCL 的 rotation 是**弧度**（渲染时才 {@code Math.toDegrees}），pos 是**模型像素**；
 * QCL 的 glTF 已由 {@code GltfModel} 乘 {@code UNIT_TO_PIXEL=16} 转成像素。
 * 两边都是像素 ⇒ 位移直接照抄，不乘系数。
 */
class GltfPose(private val model: GltfModel) {

    init {
        bind(model)
    }

    // ---- 骨骼节点 ----
    private var root: GltfModel.Node? = null      // Orbit：所有部件的公共祖先
    private var body: GltfModel.Node? = null
    private var head: GltfModel.Node? = null
    private var leftArm: GltfModel.Node? = null
    private var rightArm: GltfModel.Node? = null
    private var leftLeg: GltfModel.Node? = null
    private var rightLeg: GltfModel.Node? = null
    private var cape: GltfModel.Node? = null

    /** 各骨骼的绝对欧拉角（弧度），键是节点。 */
    private val absRot = HashMap<GltfModel.Node, FloatArray>()
    /** 各骨骼的绝对位置（FCL 坐标，绝对像素；未写入则为 null）。 */
    private val absPos = HashMap<GltfModel.Node, FloatArray>()

    // 整体（root）姿态 —— FCL 的 rootX/rootY/rootRotationX/Y/Z/rootScale
    var rootX = 0f
    var rootY = 0f
    var rootRotationX = 0f
    var rootRotationY = 0f
    var rootRotationZ = 0f
    var rootScaleY = 1f
    var rootScaleXZ = 1f

    fun bind(m: GltfModel) {
        // Orbit 是 Body 与两条腿的共同父节点（glTF 实际层级见类注释）
        root = m.findBone("Orbit") ?: m.findBone("Node_18") ?: m.findBone("blockbench_export")
        body = m.findBone("Body")
        head = m.findBone("Head")
        leftArm = m.findBone("Left_Arm")
        rightArm = m.findBone("Right_Arm")
        leftLeg = m.findBone("Left_Leg")
        rightLeg = m.findBone("Right_Leg")
        cape = m.findBone("Cape")
    }

    private var dbgTick = 0

    fun begin() {
        absRot.clear()
        absPos.clear()
        rootX = 0f
        rootY = 0f
        rootRotationX = 0f
        rootRotationY = 0f
        rootRotationZ = 0f
        rootScaleY = 1f
        rootScaleXZ = 1f
    }

    private fun rot(n: GltfModel.Node?): FloatArray? =
        if (n == null) null else absRot.getOrPut(n) { FloatArray(3) }

    private fun pos(n: GltfModel.Node?): FloatArray? =
        if (n == null) null else absPos.getOrPut(n) { FCL_BASE_OF(n).copyOf() }

    // ================= 旋转（绝对，弧度，与 FCL 同名） =================

    var leftArmRotationX: Float
        get() = rot(leftArm)?.get(0) ?: 0f
        set(v) { rot(leftArm)?.set(0, v) }
    var leftArmRotationY: Float
        get() = rot(leftArm)?.get(1) ?: 0f
        set(v) { rot(leftArm)?.set(1, v) }
    var leftArmRotationZ: Float
        get() = rot(leftArm)?.get(2) ?: 0f
        set(v) { rot(leftArm)?.set(2, v) }

    var rightArmRotationX: Float
        get() = rot(rightArm)?.get(0) ?: 0f
        set(v) { rot(rightArm)?.set(0, v) }
    var rightArmRotationY: Float
        get() = rot(rightArm)?.get(1) ?: 0f
        set(v) { rot(rightArm)?.set(1, v) }
    var rightArmRotationZ: Float
        get() = rot(rightArm)?.get(2) ?: 0f
        set(v) { rot(rightArm)?.set(2, v) }

    var leftLegRotationX: Float
        get() = rot(leftLeg)?.get(0) ?: 0f
        set(v) { rot(leftLeg)?.set(0, v) }
    var leftLegRotationY: Float
        get() = rot(leftLeg)?.get(1) ?: 0f
        set(v) { rot(leftLeg)?.set(1, v) }
    var leftLegRotationZ: Float
        get() = rot(leftLeg)?.get(2) ?: 0f
        set(v) { rot(leftLeg)?.set(2, v) }

    var rightLegRotationX: Float
        get() = rot(rightLeg)?.get(0) ?: 0f
        set(v) { rot(rightLeg)?.set(0, v) }
    var rightLegRotationY: Float
        get() = rot(rightLeg)?.get(1) ?: 0f
        set(v) { rot(rightLeg)?.set(1, v) }
    var rightLegRotationZ: Float
        get() = rot(rightLeg)?.get(2) ?: 0f
        set(v) { rot(rightLeg)?.set(2, v) }

    var headRotationX: Float
        get() = rot(head)?.get(0) ?: 0f
        set(v) { rot(head)?.set(0, v) }
    var headRotationY: Float
        get() = rot(head)?.get(1) ?: 0f
        set(v) { rot(head)?.set(1, v) }
    var headRotationZ: Float
        get() = rot(head)?.get(2) ?: 0f
        set(v) { rot(head)?.set(2, v) }

    var capeRotationX: Float
        get() = rot(cape)?.get(0) ?: 0f
        set(v) { rot(cape)?.set(0, v) }

    var bodyRotationX: Float
        get() = rot(body)?.get(0) ?: 0f
        set(v) { rot(body)?.set(0, v) }
    var bodyRotationY: Float
        get() = rot(body)?.get(1) ?: 0f
        set(v) { rot(body)?.set(1, v) }
    var bodyRotationZ: Float
        get() = rot(body)?.get(2) ?: 0f
        set(v) { rot(body)?.set(2, v) }

    // ================= 位置（绝对 FCL 坐标，像素） =================

    var leftArmPosX: Float
        get() = pos(leftArm)?.get(0) ?: FCL_BASE_LEFT_ARM[0]
        set(v) { pos(leftArm)?.set(0, v) }
    var leftArmPosY: Float
        get() = pos(leftArm)?.get(1) ?: FCL_BASE_LEFT_ARM[1]
        set(v) { pos(leftArm)?.set(1, v) }
    var leftArmPosZ: Float
        get() = pos(leftArm)?.get(2) ?: FCL_BASE_LEFT_ARM[2]
        set(v) { pos(leftArm)?.set(2, v) }

    var rightArmPosY: Float
        get() = pos(rightArm)?.get(1) ?: FCL_BASE_RIGHT_ARM[1]
        set(v) { pos(rightArm)?.set(1, v) }
    var rightArmPosZ: Float
        get() = pos(rightArm)?.get(2) ?: FCL_BASE_RIGHT_ARM[2]
        set(v) { pos(rightArm)?.set(2, v) }

    var leftLegPosZ: Float
        get() = pos(leftLeg)?.get(2) ?: FCL_BASE_LEFT_LEG[2]
        set(v) { pos(leftLeg)?.set(2, v) }
    var rightLegPosZ: Float
        get() = pos(rightLeg)?.get(2) ?: FCL_BASE_RIGHT_LEG[2]
        set(v) { pos(rightLeg)?.set(2, v) }

    var headPosY: Float
        get() = pos(head)?.get(1) ?: FCL_BASE_HEAD[1]
        set(v) { pos(head)?.set(1, v) }

    var capePosY: Float
        get() = pos(cape)?.get(1) ?: FCL_BASE_CAPE[1]
        set(v) { pos(cape)?.set(1, v) }
    var capePosZ: Float
        get() = pos(cape)?.get(2) ?: FCL_BASE_CAPE[2]
        set(v) { pos(cape)?.set(2, v) }

    var bodyPosY: Float
        get() = pos(body)?.get(1) ?: FCL_BASE_BODY[1]
        set(v) { pos(body)?.set(1, v) }
    var bodyPosZ: Float
        get() = pos(body)?.get(2) ?: FCL_BASE_BODY[2]
        set(v) { pos(body)?.set(2, v) }

    // ================= 应用到 glTF =================

    /**
     * 把绝对姿态换算成局部姿态写进 glTF 节点（每帧末尾调用一次）。
     *
     * <p>层级关系与换算规则：
     * <pre>
     *   Orbit  ← rootRot / rootPos（整体）
     *     ├── Body          local = inv(root) × bodyAbs
     *     │     ├── Head    local = inv(body) × headAbs
     *     │     ├── *_Arm   local = inv(body) × armAbs
     *     │     └── Cape    local = inv(body) × capeAbs
     *     ├── *_Leg         local = inv(root) × legAbs   （腿是 Body 的兄弟）
     * </pre>
     */
    fun apply() {
        // ★★★★★ 1.6.6：按**实测映射**把 FCL 的绝对姿态写进 glTF 骨骼。
        //
        //   ▍坐标系关系（不是猜的，是从 classic-player.gltf 的 rest translation 反推的）
        //
        //   glTF 世界坐标 = ( -FCL.x,  FCL.y + 16,  -FCL.z )
        //
        //   实测对照（U=16，glTF 的 translation 乘 16 后就是模型像素）：
        //     Head      FCL( 0,  8,  0)  → glTF( 0, 24, 0)    Y+16，X/Z 同 0
        //     Left_Arm  FCL( 5,  6,  0)  → glTF(-5, 22, 0)    X 反
        //     Left_Leg  FCL( 1.9,-4,-0.1)→ glTF(-1.9, 12, 0)  X 反
        //     Cape      FCL( 0,  8, -2)  → glTF( 0, 24, 2)    Z 反
        //
        //   这正是「绕 Y 轴旋转 180°」—— 因为 glTF 资产里 blockbench_export
        //   节点自带 rotY=180°。由此推出旋转映射：
        //     Rx(θ) → Rx(-θ)      Ry(θ) → Ry(θ)      Rz(θ) → Rz(-θ)
        //
        //   ▍FCL 的旋转中心还有 pivot
        //     FCL 的 drawPart 是 T(pos) × R × T(pivot)，即部件绕 **pos+pivot** 转：
        //       leftArm  pos(5,6,0)  pivot( 1,-4,0) → 中心( 6, 2,0)  肩部
        //       rightArm pos(-5,6,0) pivot(-1,-4,0) → 中心(-6, 2,0)
        //       legs     pos(±1.9,-4,-0.1) pivot(0,-6,0) → 中心(±1.9,-10,-0.1)  髋部
        //     glTF 骨骼的旋转中心就是节点原点，而 glTF 的原点位置恰好与
        //     FCL 的 **pos** 对应（不是 pos+pivot）—— 所以 pivot 部分要靠
        //     「先平移到 pivot、旋转、再平移回来」补出来。
        //
        //   这条链路已用 interact / idle_sub_1 的实测关键帧验证过方向正确。

        val all = listOfNotNull(root, body, head, leftArm, rightArm, leftLeg, rightLeg, cape)
        for (n in all) {
            n.resetPose()
            // ★★★ resetPose() **不重置 restScale**，而「邦友的酒」会改 root 的
            //   restScale 做 Q 弹压扁/拉伸。不在这里恢复的话，切到别的动作时
            //   压扁的 scale 会残留 ⇒ 模型一直扁着、看着"变异"（用户实测）。
            n.restScale[0] = 1f
            n.restScale[1] = 1f
            n.restScale[2] = 1f
        }

        // ---- 整体（Orbit）：FCL 的 rootX / rootY / rootRotation* / rootScale* ----
        root?.let { n ->
            n.translation[0] += -rootX          // X 反
            n.translation[1] += rootY
            if (rootRotationX != 0f || rootRotationY != 0f || rootRotationZ != 0f) {
                val q = Quat.fromEulerXYZ(-rootRotationX, rootRotationY, -rootRotationZ)
                n.rotation = q.multiply(n.restRotation)
            }
            if (rootScaleY != 1f || rootScaleXZ != 1f) {
                n.restScale[0] = rootScaleXZ
                n.restScale[1] = rootScaleY
                n.restScale[2] = rootScaleXZ
            }
        }

        // ---- 各部件：绝对旋转（带 X/Z 取反）----
        //
        // ★★★ 关键（实测得出）：**没被动画写过值的骨骼也要显式归零**。
        //
        //   实测 glTF 的 rest 旋转里，四肢自带 10° 外撇：
        //     Right_Arm rest ang = 10.00°
        //     Left_Arm  rest ang = 10.00°
        //     Right_Leg rest ang = 10.00°
        //     Left_Leg  rest ang = 10.00°
        //
        //   而原生 idle 动画在 t=0 时写的是：
        //     Left_Leg  rotation = 0°     ← 归零了！
        //     Right_Leg rotation = 0°
        //     Left_Arm  euler = (-1.58, -0.05, -1.76)  ← 也不是 rest 的 10°
        //
        //   也就是说原生动画是**绝对值覆盖**，不是"在 rest 上叠加"。
        //   我原来写 `?: continue` 跳过没值的骨骼，它们就保留了 rest 的 ±10°，
        //   左右腿外撇角度一正一负 ⇒ 看起来一只脚在前、一只脚在后。
        //
        //   ⇒ 现在：所有部件一律写入（没值就写 0），完整覆盖 rest。
        for (n in all) {
            // ★ 必须跳过 root：它的旋转来自 rootRotationX/Y/Z（已在上面写完）。
            //   「邦友的酒」的自转就是 rootRotationY，如果这里把 root 当"没写值"
            //   归零，自转当场被抹掉 —— 实测表现就是「只原地上下摆动、不转圈」。
            if (n === root) continue
            val a = absRot[n]
            if (a == null) {
                // 动画没写这根骨骼 → 显式归零（覆盖 rest 的外撇角）
                n.rotation = Quat.IDENTITY
            } else {
                n.rotation = Quat.fromEulerXYZ(-a[0], a[1], -a[2])
            }
        }

        // ---- Body 基准下沉 ----
        //
        // ★ 实测：原生 idle 动画在 t=0 给 Body 的 translation 是
        //     (-0.0000, -0.0400, 0.0000)  → ×16 = -0.64 像素
        //   也就是把躯干整体往下压 0.64 像素，让上衣下摆盖住裤腰接缝。
        //
        //   我的 proc 动画不写这个值 ⇒ 身体比腿高 0.64 像素，
        //   腰上就会露出一条缝（用户实测：只剩身体和腿的连接处有缝）。
        //
        //   这里无条件补上这个基准位移（各动画都带，属于模型自身的贴合量）。
        body?.let { n ->
            n.translation[1] += BODY_BASE_SINK
        }

        // ---- 各部件：位移 ----
        //
        // ★★★ 关键结论（实测得出）：**位移量必须按 glTF 的 rest 基准算，
        //   不能用 FCL 的 base**。
        //
        //   实测日志（待机姿态）：
        //     Head    rest=(0, 12.8, 0)   而 FCL base=(0, 8, 0)   → 差 4.8
        //     Left_Arm rest=(-5,10.8,0)   而 FCL base=(5, 6, 0)   → 差 4.8（且 X 反）
        //     Left_Leg rest=(-1.9,0,0)    而 FCL base=(1.9,-4,-0.1) → 差 4
        //
        //   两套基准的 Y 差恒定是 4（= 身体的抬升量），
        //   所以「FCL pos − FCL base」这个差值本身是可用的**相对位移**，
        //   直接叠加到 glTF 的 rest 上即可。
        //
        //   但如果某骨骼的 absPos 从未被动画写过（null），就**不要动它** ——
        //   resetPose() 已经把它复位到 rest，多加会破坏姿态。
        //
        //   之前腿/身体出现缝隙，就是因为给 Body 写了 -2.1 之类的位移、
        //   而 Body 是 Head/Arms/Cape 的父节点，子节点跟着沉下去，
        //   腿（Body 的兄弟）却没动 ⇒ 分层。
        for (n in all) {
            val p = absPos[n] ?: continue
            val b = FCL_BASE_OF(n)
            val dx = -(p[0] - b[0])
            val dy = p[1] - b[1]
            val dz = -(p[2] - b[2])
            if (dx == 0f && dy == 0f && dz == 0f) continue
            n.translation[0] += dx
            n.translation[1] += dy
            n.translation[2] += dz
        }

        // ⚠️ 不要在这里加 pivot 补偿。
        //
        //   曾经按「FCL 绕 pos+pivot 转、glTF 绕节点原点转」去做补偿
        //   d = pivot − R·pivot，结果腿被整体推下去、和腰分开（用户实测截图确认）。
        //
        //   原因：glTF 骨骼的原点**本来就是关节位置**（腿顶端 / 肩部），
        //   而 FCL 的 pos+pivot 是它自己那套建模方式算出来的数，
        //   两者只是碰巧都在「关节附近」，数值并不相等：
        //     glTF  Left_Leg 世界 y = 12
        //     FCL   leftLeg pos+pivot = -4 + (-6) = -10  → +16 换算后 = 6
        //   硬对齐反而破坏原本正确的姿态。
        //
        //   ⇒ glTF 的骨骼原点 = 正确的旋转中心，直接用即可，不要补偿。

        // ⚠️ 不要加「关节补偿」。
        //
        //   踩过的坑（连续两轮都是这个原因）：
        //   ① 给手臂+腿都加 (0,12,0) 补偿 → 手臂从肩膀扯下来；
        //   ② 只给腿加 → 腿整体上移 12 像素，腰上和身体之间多出一条横贯全身的缝。
        //
        //   根因：glTF 的骨骼原点本来就在关节处，绕它旋转是正确的。
        //   实测 Left_Leg_2 网格局部 Y 范围是 [0, +12]，即从节点原点**向下**延伸——
        //   绕原点转 = 绕腿顶端（髋部）转，接缝不动。
        //   我先前把它读成"向上延伸"才误加了补偿。

        for (n in all) {
            n.rebuildLocalMatrix()
        }
        model.recomputeWorld()
    }

    private companion object {
        // FCL PlayerModel.kt 里各 Part 的 base 坐标（静止时的绝对位置，模型像素）
        val FCL_BASE_HEAD = floatArrayOf(0f, 8f, 0f)
        val FCL_BASE_BODY = floatArrayOf(0f, 2f, 0f)
        val FCL_BASE_RIGHT_ARM = floatArrayOf(-5f, 6f, 0f)
        val FCL_BASE_LEFT_ARM = floatArrayOf(5f, 6f, 0f)
        val FCL_BASE_RIGHT_LEG = floatArrayOf(-1.9f, -4f, -0.1f)
        val FCL_BASE_LEFT_LEG = floatArrayOf(1.9f, -4f, -0.1f)
        val FCL_BASE_CAPE = floatArrayOf(0f, 8f, -2f)

        /**
         * ★ 1.6.6：FCL 各部件的 **pivot**（照 PlayerModel.kt L202-207）。
         *
         * <p>FCL 的部件绕 {@code pos + pivot} 旋转；glTF 绕节点原点（= pos）。
         * 差值必须补偿，否则腿会从身体上脱开（髋部 pivot 差 6 像素）。
         */
        val FCL_PIVOT_LEFT_ARM = floatArrayOf(1f, -4f, 0f)
        val FCL_PIVOT_RIGHT_ARM = floatArrayOf(-1f, -4f, 0f)
        val FCL_PIVOT_LEFT_LEG = floatArrayOf(0f, -6f, 0f)
        val FCL_PIVOT_RIGHT_LEG = floatArrayOf(0f, -6f, 0f)
        val FCL_PIVOT_ZERO = floatArrayOf(0f, 0f, 0f)

        fun FCL_PIVOT_OF(n: GltfModel.Node): FloatArray = when (n.name) {
            "Left_Arm" -> FCL_PIVOT_LEFT_ARM
            "Right_Arm" -> FCL_PIVOT_RIGHT_ARM
            "Left_Leg" -> FCL_PIVOT_LEFT_LEG
            "Right_Leg" -> FCL_PIVOT_RIGHT_LEG
            else -> FCL_PIVOT_ZERO
        }

        /**
         * ★ 1.6.6：四肢关节在**节点局部空间**的位置（像素）。
         *
         * <p>实测 Left_Leg_2 / Left_Arm_2 的网格局部 Y 范围都是 [0, +12]，
         * 即接缝在网格顶端 (0, +12, 0)。绕节点原点转会把接缝甩开，
         * 必须按 d = P − R·P 补偿（见 apply() 里的说明）。
         */
        val JOINT_LOCAL_PIVOT = floatArrayOf(0f, 12f, 0f)

        /**
         * ★ 1.6.6：Body 的基准下沉量（像素）。
         *
         * <p>实测原生 idle 动画 t=0 的 Body.translation.y = -0.04（×16 = -0.64）。
         * 这是模型自带的贴合量：把躯干往下压一点，让上衣下摆盖住裤腰接缝。
         * proc 动画不补这一项的话，腰上会露一条缝。
         */
        const val BODY_BASE_SINK = -0.64f

        fun FCL_BASE_OF(n: GltfModel.Node): FloatArray = when (n) {
            else -> FCL_BASE_BY_NAME[n.name] ?: FCL_BASE_HEAD
        }

        private val FCL_BASE_BY_NAME: Map<String?, FloatArray> = mapOf(
            "Head" to FCL_BASE_HEAD,
            "Body" to FCL_BASE_BODY,
            "Right_Arm" to FCL_BASE_RIGHT_ARM,
            "Left_Arm" to FCL_BASE_LEFT_ARM,
            "Right_Leg" to FCL_BASE_RIGHT_LEG,
            "Left_Leg" to FCL_BASE_LEFT_LEG,
            "Cape" to FCL_BASE_CAPE
        )
    }
}
