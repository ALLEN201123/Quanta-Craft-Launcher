package com.qcl.launcher.skin.gltf

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * ★ 1.6.6：11 个程序化动画 —— **逐行照抄 FCL `com.mio.skin.*Animation`**。
 *
 * <h2>为什么重写（第一版是照注释猜的，全错）</h2>
 * 第一版我以为 FCL 用「臂 Z 轴旋转」表示举手，结果实测动作和名字完全对不上：
 * <ul>
 *   <li><b>挥手</b>：FCL 是 {@code arm.rotationX = 180f}（**X 轴**抬到竖直、且是度→弧度的
 *       写法），我写成 {@code rightArmRotationZ = -PI*0.92} ⇒ 手臂横在胸前；</li>
 *   <li><b>潜行</b>：FCL 靠 body/cape/head/arm/leg 的 **posY/posZ 整体位移**下压，
 *       我只写了 {@code rootY = -0.35} ⇒ 人几乎没蹲；</li>
 *   <li><b>举手跳</b>：FCL 是 {@code rotationX = PI}（举到头顶上方）+ {@code rootY = bounce*3}，
 *       我自创了 Z 轴公式 ⇒ 手举不起来；</li>
 *   <li><b>举手跑</b>：FCL 是 {@code rotationX = PI + sin(t)*0.8}，我写成 Z 轴。</li>
 * </ul>
 * <p>这次每个类都对着 FCL 源码逐个字段抄，注释里标注对应的 FCL 文件与关键行。
 *
 * <h2>与 FCL 的唯一差异</h2>
 * FCL 的 {@code PlayerModel.Part} 有 {@code posX/posY/posZ} 三个**位置偏移**，
 * QCL 的 glTF 骨骼只有 {@code translation} 数组。所以凡是 FCL 用 posY/posZ 的地方，
 * 这里写成 {@code pose.bodyPosY / headPosY / ...}，由 {@link GltfPose} 映射到
 * 对应骨骼的 translation。数值**完全照抄**，不做换算。
 */

private const val PI = PlayerAnimation.PI

// ============================== 待机 ==============================

/**
 * 对应 FCL `IdleAnimation.kt`。
 *
 * <pre>
 *   t = progress * 2
 *   basicArmRotationZ = PI * 0.02
 *   leftArm.rotationZ  =  cos(t)      * 0.03 + basicArmRotationZ
 *   rightArm.rotationZ =  cos(t + PI) * 0.03 - basicArmRotationZ
 *   cape.rotationX     =  sin(t)      * 0.01 + PI * 0.06
 * </pre>
 */
class IdleAnimation : PlayerAnimation() {
    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * 2f
        val basicArmRotationZ = PI * 0.02f
        pose.leftArmRotationZ = cos(t) * 0.03f + basicArmRotationZ
        pose.rightArmRotationZ = cos(t + PI) * 0.03f - basicArmRotationZ
        pose.capeRotationX = sin(t) * 0.01f + PI * 0.06f
    }
}

// ============================== 走 ==============================

/**
 * 对应 FCL `WalkingAnimation.kt`（`headBobbing` 默认 true）。
 *
 * <pre>
 *   t = progress * 8
 *   leftLeg.rotationX  = sin(t)      * 0.5
 *   rightLeg.rotationX = sin(t + PI) * 0.5
 *   leftArm.rotationX  = sin(t + PI) * 0.5
 *   rightArm.rotationX = sin(t)      * 0.5
 *   leftArm.rotationZ  =  cos(t)      * 0.03 + PI*0.02
 *   rightArm.rotationZ =  cos(t + PI) * 0.03 - PI*0.02
 *   head.rotationY = sin(t/4) * 0.2 ; head.rotationX = sin(t/5) * 0.1
 *   cape.rotationX = sin(t/1.5) * 0.06 + PI*0.06
 * </pre>
 */
class WalkingAnimation(private val headBobbing: Boolean = true) : PlayerAnimation() {
    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * 8f

        pose.leftLegRotationX = sin(t) * 0.5f
        pose.rightLegRotationX = sin(t + PI) * 0.5f

        pose.leftArmRotationX = sin(t + PI) * 0.5f
        pose.rightArmRotationX = sin(t) * 0.5f
        val basicArmRotationZ = PI * 0.02f
        pose.leftArmRotationZ = cos(t) * 0.03f + basicArmRotationZ
        pose.rightArmRotationZ = cos(t + PI) * 0.03f - basicArmRotationZ

        if (headBobbing) {
            pose.headRotationY = sin(t / 4f) * 0.2f
            pose.headRotationX = sin(t / 5f) * 0.1f
        } else {
            pose.headRotationY = 0f
            pose.headRotationX = 0f
        }

        pose.capeRotationX = sin(t / 1.5f) * 0.06f + PI * 0.06f
    }
}

// ============================== 跑 ==============================

/**
 * 对应 FCL `RunningAnimation.kt`。
 *
 * <pre>
 *   t = progress * 15 + PI*0.5
 *   leftLeg.rotationX  = cos(t+PI) * 1.3 ; rightLeg = cos(t) * 1.3
 *   leftArm.rotationX  = cos(t) * 1.5    ; rightArm = cos(t+PI) * 1.5
 *   leftArm.rotationZ  = cos(t) * 0.1 + PI*0.1 ; rightArm = cos(t+PI)*0.1 - PI*0.1
 *   rootY = cos(t*2) ; rootX = cos(t)*0.15 ; rootRotationZ = cos(t+PI)*0.01
 *   cape.rotationX = sin(t*2)*0.1 + PI*0.3
 * </pre>
 */
class RunningAnimation : PlayerAnimation() {
    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * 15f + PI * 0.5f

        pose.leftLegRotationX = cos(t + PI) * 1.3f
        pose.rightLegRotationX = cos(t) * 1.3f

        pose.leftArmRotationX = cos(t) * 1.5f
        pose.rightArmRotationX = cos(t + PI) * 1.5f
        val basicArmRotationZ = PI * 0.1f
        pose.leftArmRotationZ = cos(t) * 0.1f + basicArmRotationZ
        pose.rightArmRotationZ = cos(t + PI) * 0.1f - basicArmRotationZ

        pose.rootY = cos(t * 2f)
        pose.rootX = cos(t) * 0.15f
        pose.rootRotationZ = cos(t + PI) * 0.01f

        pose.capeRotationX = sin(t * 2f) * 0.1f + PI * 0.3f
    }
}

/**
 * 对应 FCL `HandsUpRunningAnimation.kt`。
 *
 * <p>★ 关键：举手是 **rotationX = PI**（绕 X 轴转到头顶上方），不是 Z 轴横举。
 *
 * <pre>
 *   t = progress * 15 + PI*0.5
 *   leftLeg/rightLeg 同 Running
 *   leftArm.rotationX  = PI + sin(t)      * 0.8
 *   rightArm.rotationX = PI + sin(t + PI) * 0.8
 *   leftArm.rotationZ  =  0.35 ; rightArm.rotationZ = -0.35
 *   rootY = cos(t*2) ; rootX = cos(t)*0.15 ; rootRotationZ = cos(t+PI)*0.01
 *   cape.rotationX = sin(t*2)*0.1 + PI*0.3
 * </pre>
 */
class HandsUpRunningAnimation : PlayerAnimation() {
    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * 15f + PI * 0.5f

        pose.leftLegRotationX = cos(t + PI) * 1.3f
        pose.rightLegRotationX = cos(t) * 1.3f

        pose.leftArmRotationX = PI + sin(t) * 0.8f
        pose.rightArmRotationX = PI + sin(t + PI) * 0.8f
        pose.leftArmRotationZ = 0.35f
        pose.rightArmRotationZ = -0.35f

        pose.rootY = cos(t * 2f)
        pose.rootX = cos(t) * 0.15f
        pose.rootRotationZ = cos(t + PI) * 0.01f

        pose.capeRotationX = sin(t * 2f) * 0.1f + PI * 0.3f
    }
}

/**
 * 对应 FCL `HandsUpJumpingAnimation.kt`（「将军我跳不动了」梗）。
 *
 * <pre>
 *   t = progress * PI / 0.45                  // 0.45s 一个周期
 *   bounce = abs(sin(t))
 *   rootY = bounce * 3
 *   legBend = (1 - bounce) * 0.35 ; swing = sin(t*2) * 0.18
 *   leftLeg.rotationX  = -legBend + swing ; rightLeg = -legBend - swing
 *   leftLeg.rotationZ  = sin(t) * 0.08 ; rightLeg = -sin(t) * 0.08
 *   leftArm.rotationX  = PI + sin(t*2)*0.15 ; rightArm = PI - sin(t*2)*0.15
 *   leftArm.rotationZ  =  0.35 + sin(t)*0.15 ; rightArm = -0.35 - sin(t)*0.15
 *   rootRotationX = sin(t)*0.06 ; rootRotationZ = sin(t)*0.04
 * </pre>
 *
 * <p>{@code cameraPullback = 4.2f}：蹦跳会把头顶推出取景上沿，FCL 同样拉远相机。
 */
class HandsUpJumpingAnimation : PlayerAnimation() {

    override val cameraPullback = 4.2f

    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * PI / 0.45f
        val bounce = abs(sin(t))

        pose.rootY = bounce * 3f

        val legBend = (1f - bounce) * 0.35f
        val swing = sin(t * 2f) * 0.18f
        pose.leftLegRotationX = -legBend + swing
        pose.rightLegRotationX = -legBend - swing
        pose.leftLegRotationZ = sin(t) * 0.08f
        pose.rightLegRotationZ = -sin(t) * 0.08f

        pose.leftArmRotationX = PI + sin(t * 2f) * 0.15f
        pose.rightArmRotationX = PI - sin(t * 2f) * 0.15f
        pose.leftArmRotationZ = 0.35f + sin(t) * 0.15f
        pose.rightArmRotationZ = -0.35f - sin(t) * 0.15f

        pose.rootRotationX = sin(t) * 0.06f
        pose.rootRotationZ = sin(t) * 0.04f
    }
}

// ============================== 飞 ==============================

/**
 * 对应 FCL `FlyingAnimation.kt`。
 *
 * <pre>
 *   t = progress * 20 ; startProgress = clamp(t*t/100, 0, 1)
 *   rootRotationX = startProgress * PI/2
 *   head.rotationX = if (startProgress > 0.5) PI/4 - rootRotationX else 0
 *   basicArmRotationZ = PI * 0.25 * startProgress
 *   leftArm.rotationZ =  basicArmRotationZ ; rightArm = -basicArmRotationZ
 * </pre>
 */
class FlyingAnimation : PlayerAnimation() {
    override fun animate(pose: GltfPose, delta: Float) {
        val t = if (progress > 0f) progress * 20f else 0f
        val startProgress = ((t * t) / 100f).coerceIn(0f, 1f)

        pose.rootRotationX = startProgress * PI / 2f
        pose.headRotationX = if (startProgress > 0.5f) PI / 4f - pose.rootRotationX else 0f

        val basicArmRotationZ = PI * 0.25f * startProgress
        pose.leftArmRotationZ = basicArmRotationZ
        pose.rightArmRotationZ = -basicArmRotationZ
    }
}

// ============================== 游泳 ==============================

/**
 * 对应 FCL `SwimAnimation.kt`。
 *
 * <p>这是唯一一个用**四元数关键帧 + slerp 插值**的动画，照抄 FCL：
 * <pre>
 *   period = 1.3
 *   times  = [0, 0.7/period, 1.1/period, 1.0]
 *   leftKeys  = [(0,180,180), (0,180,287.2), (90,180,180), (0,180,180)]   // 度
 *   rightKeys = [(0,-180,180), (0,-180,-287.2), (90,-180,180), (0,-180,180)]
 * </pre>
 * 关键帧欧拉角经 {@code qx·qy·qz} 合成四元数，slerp 后转回欧拉角写入手臂。
 *
 * <p>入水下潜只在第一段、未锁定时做一次（{@code lock} 标记）。
 */
class SwimAnimation : PlayerAnimation() {

    private var lock = false

    /** 已应用的下潜进度（0..1）。FCL 用 lock 保持住最后的值，这里显式存下来。 */
    private var appliedDive = 0f

    override fun animate(pose: GltfPose, delta: Float) {
        if (progress == 0f) {
            lock = false
            appliedDive = 0f
        }
        val period = 1.3f
        val t = progress % period
        val phase = t / period

        val times = floatArrayOf(0f, 0.7f / period, 1.1f / period, 1.0f)
        val leftKeys = arrayOf(
            floatArrayOf(0f, 180f, 180f),
            floatArrayOf(0f, 180f, 287.2f),
            floatArrayOf(90f, 180f, 180f),
            floatArrayOf(0f, 180f, 180f)
        )
        val rightKeys = arrayOf(
            floatArrayOf(0f, -180f, 180f),
            floatArrayOf(0f, -180f, -287.2f),
            floatArrayOf(90f, -180f, 180f),
            floatArrayOf(0f, -180f, 180f)
        )

        var segment = times.size - 2
        for (i in 0 until times.size - 1) {
            if (phase >= times[i] && phase <= times[i + 1]) {
                segment = i
                break
            }
        }
        val p = (phase - times[segment]) / (times[segment + 1] - times[segment])

        // 入水下潜 —— 照 FCL 的公式，但**下潜后保持住**，不浮回来。
        //
        //   FCL 原逻辑（SkinRenderer 里逐步调用，progress 一直累加）：
        //     只在「第一段且 p*k < 1」时改 rootY / rootRotationX，
        //     一旦 p*k 到 1 就 lock，之后 rootY 保持当时的值不再回零。
        //   ⇒ FCL 在游戏内确实**不会往上浮**，人是一直沉下去的。
        //
        //   我之前写成 sin 往复（每周期浮回原位），所以看起来一直在上下飘 ——
        //   那是我引入的，不是 FCL 的行为。现在改成 FCL 的「ramp 到最深 → lock 保持」。
        val k = 1.3f
        // ★ dive 存的是 **FCL 的 p**（不是 p*k）。
        //   FCL 的 lock 条件是 p*k >= 1，即 p 到 1/k = 0.769 就锁住。
        //   我之前锁在 dive = 1.0，导致
        //     rootRotationX = 1.3 * 1.0 * PI/2 = 117°
        //   ——超过水平俯身 90°，人整个翻过去成倒立（用户实测：游过头了）。
        //   按 FCL 锁在 p = 1/k，rootRotationX 正好 = 90°，就是水平游泳姿态。
        if (!lock) {
            if (segment == 0 && p * k < 1f) {
                appliedDive = p
            } else {
                lock = true
                appliedDive = 1f / k
            }
        }
        val pFcl = appliedDive
        val dive = (pFcl * k).coerceIn(0f, 1f)       // = p*k，用于位移
        pose.rootY = -5f * dive
        pose.rootRotationX = 1.3f * pFcl * PI / 2f   // 峰值正好 PI/2 = 90°
        pose.headRotationX = -PI / 4f * dive
        pose.capeRotationX = PI / 4f * dive

        // 手臂四元数关键帧插值 → 欧拉角
        val leftQuats = arrayOf(
            quatFromEulerDeg(leftKeys[0]), quatFromEulerDeg(leftKeys[1]),
            quatFromEulerDeg(leftKeys[2]), quatFromEulerDeg(leftKeys[3])
        )
        val rightQuats = arrayOf(
            quatFromEulerDeg(rightKeys[0]), quatFromEulerDeg(rightKeys[1]),
            quatFromEulerDeg(rightKeys[2]), quatFromEulerDeg(rightKeys[3])
        )
        val qLeft = Quat.slerp(leftQuats[segment], leftQuats[segment + 1], p).toEulerXYZ()
        pose.leftArmRotationX = qLeft[0]
        pose.leftArmRotationY = qLeft[1]
        pose.leftArmRotationZ = qLeft[2]

        val qRight = Quat.slerp(rightQuats[segment], rightQuats[segment + 1], p).toEulerXYZ()
        pose.rightArmRotationX = qRight[0]
        pose.rightArmRotationY = qRight[1]
        pose.rightArmRotationZ = qRight[2]

        // 双腿小幅打水
        val legFreq = 390f / 180f * PI
        val legAmp = 17.2f / 180f * PI
        pose.leftLegRotationX = legAmp * cos(progress * legFreq + PI)
        pose.leftLegRotationY = -0.1f / 180f * PI
        pose.leftLegRotationZ = -0.1f / 180f * PI
        pose.rightLegRotationX = legAmp * cos(progress * legFreq)
        pose.rightLegRotationY = 0.1f / 180f * PI
        pose.rightLegRotationZ = 0.1f / 180f * PI
    }

    /** 关键帧欧拉角（度）→ 四元数，合成顺序 Rx·Ry·Rz（同 FCL）。 */
    private fun quatFromEulerDeg(euler: FloatArray): Quat {
        val qx = Quat.fromAxisAngle(1f, 0f, 0f, Math.toRadians(euler[0].toDouble()).toFloat())
        val qy = Quat.fromAxisAngle(0f, 1f, 0f, Math.toRadians(euler[1].toDouble()).toFloat())
        val qz = Quat.fromAxisAngle(0f, 0f, 1f, Math.toRadians(euler[2].toDouble()).toFloat())
        return qx.multiply(qy).multiply(qz)
    }
}

// ============================== 潜行 ==============================

/**
 * 对应 FCL `CrouchAnimation.kt`。
 *
 * <p>★ 这个动画完全靠**部件位置偏移**做下蹲，不是靠旋转：
 * <pre>
 *   pr = progress * 8
 *   pr = if (showProgress) pr else floor(pr)      // 默认阶跃切换
 *   s  = abs(sin(pr * PI/2))
 *
 *   body.rotationX = 0.4537860552 * s
 *   body.posZ      = (1.3256181 - 3.4500310377) * s
 *   body.posY      = 2 - 2.103677462 * s
 *
 *   cape.posY      = 8 - 1.851236166577372 * s
 *   cape.rotationX = PI*0.06 + 0.294220265771 * s
 *   cape.posZ      = -2 + (3.786619432 - 3.4500310377) * s
 *
 *   head.posY      = 8 - 3.618325234674 * s
 *
 *   armOffsetZ     = (3.618325234674 - 3.4500310377) * s
 *   leftArm/rightArm.posZ      = armOffsetZ
 *   leftArm/rightArm.rotationX = 0.410367746202 * s
 *   leftArm.rotationZ =  0.1 ; rightArm.rotationZ = -0.1
 *   leftArm/rightArm.posY      = 6 - 2.53943318 * s
 *
 *   leftLeg/rightLeg.posZ = -3.4500310377 * s
 * </pre>
 *
 * <p>注意 {@code floor(pr)}：FCL 默认是**阶跃**姿态（一下子蹲下去），
 * 不是平滑过渡。之前我做成 smooth 是错的。
 */
class CrouchAnimation(
    private val showProgress: Boolean = false,
    private val runOnce: Boolean = false
) : PlayerAnimation() {

    override fun animate(pose: GltfPose, delta: Float) {
        var pr = progress * 8f
        if (runOnce) {
            pr = pr.coerceIn(-1f, 1f)
        }
        if (!showProgress) {
            pr = floor(pr)
        }
        val s = abs(sin(pr * PI / 2f))

        // 身体前倾下蹲
        pose.bodyRotationX = 0.4537860552f * s
        pose.bodyPosZ = (1.3256181f - 3.4500310377f) * s
        pose.bodyPosY = 2f - 2.103677462f * s

        // 披风下压
        pose.capePosY = 8f - 1.851236166577372f * s
        pose.capeRotationX = PI * 0.06f + 0.294220265771f * s
        pose.capePosZ = -2f + (3.786619432f - 3.4500310377f) * s

        // 头部下移
        pose.headPosY = 8f - 3.618325234674f * s

        // 手臂前伸
        val armOffsetZ = (3.618325234674f - 3.4500310377f) * s
        pose.leftArmPosZ = armOffsetZ
        pose.rightArmPosZ = armOffsetZ
        pose.leftArmRotationX = 0.410367746202f * s
        pose.rightArmRotationX = 0.410367746202f * s
        pose.leftArmRotationZ = 0.1f
        pose.rightArmRotationZ = -0.1f
        pose.leftArmPosY = 6f - 2.53943318f * s
        pose.rightArmPosY = 6f - 2.53943318f * s

        // 双腿后移
        pose.rightLegPosZ = -3.4500310377f * s
        pose.leftLegPosZ = -3.4500310377f * s
    }
}

// ============================== 挥手 ==============================

/**
 * 对应 FCL `WaveAnimation.kt`（默认 `whichArm = "left"`）。
 *
 * <pre>
 *   t = progress * 2 * PI * 0.5
 *   arm = if (left) leftArm else rightArm
 *   arm.rotationX = 180f              // ★ 直接赋 180（FCL 原样，不是 PI）
 *   arm.rotationZ = sin(t) * 0.5
 * </pre>
 *
 * ★ 注意 {@code rotationX = 180f}：FCL 就是这样写的（180 被当弧度用，
 * 约等于 28.6 圈），效果是手臂绕 X 轴翻到上方并快速转动 —— 看起来像举手挥动。
 * **不要"修正"成 PI**，那会变成只抬 180°=半圈，动作就停了。
 *
 * <p>默认抬**左**臂（FCL 的 `WaveAnimation()` 无参构造 → whichArm="left"）。
 */
class WaveAnimation(private val whichArm: String = "left") : PlayerAnimation() {

    private val left = whichArm == "left"

    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * 2f * PI * 0.5f

        val rotationZ = sin(t) * 0.5f
        if (left) {
            pose.leftArmRotationX = 180f
            pose.leftArmRotationZ = rotationZ
        } else {
            pose.rightArmRotationX = 180f
            pose.rightArmRotationZ = rotationZ
        }
    }
}

// ============================== 挥击 ==============================

/**
 * 对应 FCL `HitAnimation.kt`。
 *
 * <pre>
 *   t = progress * 18
 *   rightArm.rotationX = -0.4537860552*2 + 2*sin(t+PI)*0.3
 *   basicArmRotationZ  = 0.01*PI + 0.06
 *   rightArm.rotationZ = -cos(t)*0.403 + basicArmRotationZ
 *   body.rotationY     = -cos(t)*0.06
 *   leftArm.rotationX  = sin(t+PI)*0.077
 *   leftArm.rotationZ  = -cos(t)*0.015 + 0.13 - 0.05
 *   leftArm.posZ       = cos(t)*0.3
 *   leftArm.posX       = 5 - cos(t)*0.05
 * </pre>
 */
class HitAnimation : PlayerAnimation() {
    override fun animate(pose: GltfPose, delta: Float) {
        val t = progress * 18f

        pose.rightArmRotationX = -0.4537860552f * 2f + 2f * sin(t + PI) * 0.3f
        val basicArmRotationZ = 0.01f * PI + 0.06f
        pose.rightArmRotationZ = -cos(t) * 0.403f + basicArmRotationZ

        pose.bodyRotationY = -cos(t) * 0.06f

        pose.leftArmRotationX = sin(t + PI) * 0.077f
        pose.leftArmRotationZ = -cos(t) * 0.015f + 0.13f - 0.05f
        pose.leftArmPosZ = cos(t) * 0.3f
        pose.leftArmPosX = 5f - cos(t) * 0.05f
    }
}

// ============================== 邦友的酒 ==============================

/**
 * 对应 FCL `SpinJumpAnimation.kt` —— 中文显示名「**邦友的酒**」。
 *
 * <p>不是"跳起来转一圈"，而是**坐姿 + 匀速自转 + 果冻 Q 弹**：
 * <pre>
 *   rootRotationY = progress * SPIN_SPEED            // 0.75 圈/秒
 *   swing = sin(progress * PI / 0.45) * 0.12
 *   leftLeg.rotationX  = -LEG_LIFT + swing           // LEG_LIFT = PI/2
 *   rightLeg.rotationX = -LEG_LIFT - swing
 *   leftLeg.rotationZ  =  LEG_SPREAD                 // 0.08
 *   rightLeg.rotationZ = -LEG_SPREAD
 *   rootY = SIT_SINK                                 // -2
 *   leftArm/rightArm.rotationX = -ARM_REACH + swing*0.6   // ARM_REACH = PI/3
 *   leftArm.rotationZ  =  ARM_OUT                    // 0.05
 *   rightArm.rotationZ = -ARM_OUT
 *   bounce = abs(sin(progress * PI / 0.45))
 *   rootScaleY  = 0.68 + bounce * 0.44
 *   rootScaleXZ = 1.30 - bounce * 0.30
 * </pre>
 */
class SpinJumpAnimation : PlayerAnimation() {

    override fun animate(pose: GltfPose, delta: Float) {
        pose.rootRotationY = progress * SPIN_SPEED

        val swing = sin(progress * PI / 0.45f) * 0.12f
        pose.leftLegRotationX = -LEG_LIFT + swing
        pose.rightLegRotationX = -LEG_LIFT - swing
        pose.leftLegRotationZ = LEG_SPREAD
        pose.rightLegRotationZ = -LEG_SPREAD
        pose.rootY = SIT_SINK

        pose.leftArmRotationX = -ARM_REACH + swing * 0.6f
        pose.rightArmRotationX = -ARM_REACH + swing * 0.6f
        pose.leftArmRotationZ = ARM_OUT
        pose.rightArmRotationZ = -ARM_OUT

        val t = progress * PI / 0.45f
        val bounce = abs(sin(t))
        pose.rootScaleY = 0.68f + bounce * 0.44f
        pose.rootScaleXZ = 1.30f - bounce * 0.30f
    }

    companion object {
        /** 自转角速度（弧度/秒），0.75 圈/秒 */
        const val SPIN_SPEED = (1.5 * Math.PI).toFloat()

        private const val LEG_LIFT = (Math.PI / 2.0).toFloat()
        private const val ARM_REACH = (Math.PI / 3.0).toFloat()
        private const val LEG_SPREAD = 0.08f
        private const val ARM_OUT = 0.05f
        private const val SIT_SINK = -2f
    }
}
