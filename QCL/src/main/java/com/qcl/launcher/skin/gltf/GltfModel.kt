package com.qcl.launcher.skin.gltf

import android.content.Context
import android.opengl.GLES20
import android.opengl.Matrix
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 玩家模型 GLTF 加载与渲染（刚体节点层级，无蒙皮）。
 * 模型资产来自 Modrinth App (modrinth/code) packages/assets/models，GPL-3.0。
 *
 * 模型为刚体层级（部件挂点旋转带动子网格），与逐部件矩阵渲染同构：
 * 绘制时按节点树深度优先遍历，世界矩阵 = 父世界 × 节点局部（T·R·S）。
 * 加载时统一预缩放（模型单位 = 1/16 MC 像素 → 像素单位）并把模型平移到
 * 以原点为中心（对齐相机的固定距离公式），非腿部部件整体抬高
 * （复刻 3D Skin Layers 的偏移校正，同 Axolotl）。
 *
 * 烘焙动画（[GltfClip]）按 GLTF 规范以 LINEAR 插值绝对覆写节点局部平移/旋转，
 * 无通道的节点保持 rest 姿势；平移通道同样预缩放为像素单位。
 * 所有 GL 调用须在渲染线程执行。
 */
class GltfModel private constructor() {

    /** 层级节点：rest 姿势 + clip 采样写入的运行时姿势 */
    inner class Node internal constructor(val name: String?) {
        val children = ArrayList<Node>()

        /** ★ 1.6.6：按名字找骨骼（程序化动画用），递归整棵层级树。 */
        fun findBoneByName(target: String): Node? {
            if (name == target) return this
            for (c in children) {
                val r = c.findBoneByName(target)
                if (r != null) return r
            }
            return null
        }
        var meshes: List<GltfMesh> = emptyList()

        // rest 姿势（像素单位，含居中平移与部件抬高）
        var restTranslation = FloatArray(3)
        var restRotation = Quat.IDENTITY
        var restScale = FloatArray(3) { 1f }

        // 运行时姿势（clip 采样覆写，无通道时与 rest 相同）
        var translation = FloatArray(3)
        var rotation = Quat.IDENTITY

        var localMatrix = FloatArray(16)
        var worldMatrix = FloatArray(16)

        fun resetPose() {
            System.arraycopy(restTranslation, 0, translation, 0, 3)
            rotation = restRotation
            rebuildLocalMatrix()
        }

        fun rebuildLocalMatrix() {
            rotation.writeRotationTo(localMatrix, 0, restScale[0], restScale[1], restScale[2])
            localMatrix[12] = translation[0]
            localMatrix[13] = translation[1]
            localMatrix[14] = translation[2]
            localMatrix[3] = 0f
            localMatrix[7] = 0f
            localMatrix[11] = 0f
            localMatrix[15] = 1f
        }
    }

    /**
     * ★ 1.6.6：按名字找骨骼（程序化动画用）。
     *
     * <p>直接用 {@code nodes} 这个**扁平列表**（parse 时建立的，含全部节点），
     * 不必递归 children —— 既省事，也绕开 inner class 的可见性判定。
     */
    fun findBone(target: String): Node? =
        nodes.firstOrNull { it.name == target }



    /** 网格（单个 primitive）：顶点位置/UV/索引 VBO，惰性上传 */
    inner class GltfMesh internal constructor(
        val name: String?,
        val materialName: String,
        private val positions: FloatArray,
        private val uvs: FloatArray,
        private val indices: ShortArray
    ) {
        val indexCount = indices.size
        val boundsMin = FloatArray(3)
        val boundsMax = FloatArray(3)

        /** 体素化第二层定义（仅 *_Layer 网格，[宽, 高, 深, u, v]），皮肤更新时重建 */
        var layerDefinition: IntArray? = null

        /** 已重建的体素化第二层（存在时替代零厚度面片绘制） */
        var solidLayer: SolidSkinLayer? = null

        private var vboPositions = 0
        private var vboUvs = 0
        private var vboIndices = 0

        fun draw(
            positionLocation: Int,
            texCoordLocation: Int,
            normalLocation: Int,
            lightMixLocation: Int,
            mvpMatrixLocation: Int,
            normalMatrixLocation: Int,
            mvpMatrix: FloatArray,
            normalMatrix: FloatArray
        ) {
            if (vboPositions == 0) {
                uploadToGpu()
            }
            GLES20.glUniformMatrix4fv(mvpMatrixLocation, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(normalMatrixLocation, 1, false, normalMatrix, 0)
            GLES20.glUniform1f(lightMixLocation, 0f)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboPositions)
            GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, 0, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboUvs)
            GLES20.glVertexAttribPointer(texCoordLocation, 2, GLES20.GL_FLOAT, false, 0, 0)
            // 基础网格无法线：法线属性禁用并给常量值（lightMix=0 时不参与光照）
            GLES20.glDisableVertexAttribArray(normalLocation)
            GLES20.glVertexAttrib3f(normalLocation, 0f, 1f, 0f)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, vboIndices)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        fun resetGpuResources() {
            if (vboPositions != 0) {
                GLES20.glDeleteBuffers(3, intArrayOf(vboPositions, vboUvs, vboIndices), 0)
                vboPositions = 0
                vboUvs = 0
                vboIndices = 0
            }
        }

        private fun uploadToGpu() {
            val ids = IntArray(3)
            GLES20.glGenBuffers(3, ids, 0)
            vboPositions = ids[0]
            vboUvs = ids[1]
            vboIndices = ids[2]
            uploadBuffer(vboPositions, positions)
            uploadBuffer(vboUvs, uvs)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, vboIndices)
            GLES20.glBufferData(
                GLES20.GL_ELEMENT_ARRAY_BUFFER,
                indices.size * 2,
                shortBuffer(indices),
                GLES20.GL_STATIC_DRAW
            )
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        }

        private fun uploadBuffer(id: Int, data: FloatArray) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id)
            GLES20.glBufferData(
                GLES20.GL_ARRAY_BUFFER,
                data.size * 4,
                floatBuffer(data),
                GLES20.GL_STATIC_DRAW
            )
        }
    }

    /** 烘焙动画片段：按 GLTF 规范 LINEAR 插值，绝对覆写目标节点局部平移/旋转 */
    inner class GltfClip internal constructor(
        val name: String,
        val duration: Float,
        internal val channels: List<ClipChannel>
    )

    inner class ClipChannel internal constructor(
        private val node: Node,
        private val times: FloatArray,
        private val translations: FloatArray?,
        private val rotations: Array<Quat>?
    ) {
        /** 在 time 处采样并写入节点姿势 */
        fun apply(time: Float) {
            if (times.isEmpty()) {
                return
            }
            // 定位时间所在段（times 升序），段外钳制到端点
            var seg = 0
            while (seg < times.size - 2 && time > times[seg + 1]) {
                seg++
            }
            val f = segmentFraction(time, seg)
            if (translations != null) {
                val t0 = seg * 3
                for (k in 0 until 3) {
                    node.translation[k] =
                        translations[t0 + k] + (translations[t0 + 3 + k] - translations[t0 + k]) * f
                }
            } else if (rotations != null) {
                node.rotation = Quat.slerp(rotations[seg], rotations[seg + 1], f)
            }
            node.rebuildLocalMatrix()
        }

        private fun segmentFraction(time: Float, seg: Int): Float {
            if (seg >= times.size - 1) {
                return 0f
            }
            val span = times[seg + 1] - times[seg]
            return if (span <= 0f) 0f else ((time - times[seg]) / span).coerceIn(0f, 1f)
        }
    }

    private val nodes = ArrayList<Node>()
    private val rootNodes = ArrayList<Node>()
    private val drawOrder = ArrayList<Node>()
    private val clips = ArrayList<GltfClip>()

    private var currentClip: GltfClip? = null
    private var time = 0f

    /** 当前 clip 的累计经过时间（不取模，用于检测循环回绕） */
    private var elapsed = 0f

    private val tempMatrix = FloatArray(16)

    // ---- 对外 API ----

    fun findClip(id: String): GltfClip? = clips.firstOrNull { it.name == id }

    /** 当前 clip 的播放时间（无 clip 时为 0） */
    fun clipTime(): Float = time

    /**
     * 判断当前 clip 是否已完整播放过一轮：循环播放 time 对 duration 取模会回绕到 0，
     * 用累计经过时间与播放时间比较检测回绕（首次调用时经过时间尚未积累，恒为 false）。
     */
    fun clipElapsedAtLeast(clipId: String): Boolean {
        val clip = currentClip ?: return false
        if (clip.name != clipId || clip.duration <= 0f) {
            return false
        }
        return elapsed >= clip.duration
    }

    /** 切换动画：全部节点恢复 rest 后由新 clip 驱动；未知 id 返回 false */
    fun playAnimation(id: String): Boolean {
        val clip = findClip(id) ?: return false
        currentClip = clip
        time = 0f
        elapsed = 0f
        nodes.forEach { it.resetPose() }
        return true
    }

    fun update(deltaSeconds: Float) {
        val clip = currentClip
        if (clip != null) {
            elapsed += deltaSeconds
            time = (time + deltaSeconds) % clip.duration
            for (channel in clip.channels) {
                channel.apply(time)
            }
        }
        computeWorldMatrices()
    }

    /**
     * 体素化第二层开关（照 FCL）：关闭时 `*_Layer` 网格回落零厚度面片。
     */
    var solidLayerEnabled = true

    /**
     * ★ 2026-10-09 补回 FCL 的这一对（此前整段缺失）：
     * 身体与腿部分离开关：关闭时上身与腿部贴合，腰部共面接缝可能闪烁。
     *
     * <p>★ 用<b>自定义 setter</b>，与 FCL 完全一致：赋值即生效 ——
     *   写成普通字段的话，`setUpperBodySeparated(false)` 只改了个布尔值，
     *   抬起量根本没重算 ⇒ 开关看起来"没用"。FCL 正是靠这个 setter 自动 apply。
     */
    var upperBodySeparated = true
        set(value) {
            if (field == value) {
                return
            }
            field = value
            applyUpperBodyLift()
        }

    /** 当前已应用到 LIFT_NODES 的总抬高量（0 = 未分离）。 */
    private var appliedLift = 0f

    /**
     * 按分离开关重设上身部件的 rest 抬高量，随后重新居中并恢复 rest 姿势。
     * ★ 照 FCL `GltfModel.applyUpperBodyLift`（此前缺失）。
     */
    fun applyUpperBodyLift() {
        val lift = if (upperBodySeparated) UPPER_BODY_LIFT else 0f
        if (lift == appliedLift) {
            return
        }
        val delta = lift - appliedLift
        appliedLift = lift
        for (node in nodes) {
            if (node.name in LIFT_NODES) {
                node.restTranslation[1] += delta
                node.rebuildLocalMatrix()
            }
        }
        centerModel()
        nodes.forEach { it.resetPose() }
    }

    /**
     * 按 material 分组绘制（**照 FCL 的两遍式**）。
     *
     * ★ 2026-10-09 用户实测修复「中间那个人物的叠层纹理比 FCL 少很多」：
     *   原来只有**一遍** —— 有体素层的网格就只画实心体素立方体，而体素化只收 alpha≥阈值的不透明像素，
     *   **叠层里所有半透明像素全被丢掉了**（帽子/外套的半透部分、以及给出层次感的那些像素）。
     *   FCL 是两遍：
     *     ① 正常深度写入 —— 有体素层就画体素立方体，其余画面片；
     *     ② `glDepthMask(false)` + `GL_LESS` —— 把**原始零厚度面片再画一遍**，把半透明像素补回来
     *       （面片在体素表面内侧，深度量化同值时不盖染立方体）。
     */
    fun draw(
        positionLocation: Int,
        texCoordLocation: Int,
        normalLocation: Int,
        lightMixLocation: Int,
        mvpMatrixLocation: Int,
        normalMatrixLocation: Int,
        mvpBase: FloatArray,
        modelBase: FloatArray,
        capeOnly: Boolean
    ) {
        // 第一遍：正常深度写入
        drawMeshes(mvpBase, modelBase, capeOnly) { mesh, mvp, normalMatrix ->
            val layer = if (capeOnly || !solidLayerEnabled) null else mesh.solidLayer
            if (layer != null) {
                layer.draw(
                    positionLocation, texCoordLocation, normalLocation, lightMixLocation,
                    mvpMatrixLocation, normalMatrixLocation, mvp, normalMatrix
                )
            } else {
                mesh.draw(
                    positionLocation, texCoordLocation, normalLocation, lightMixLocation,
                    mvpMatrixLocation, normalMatrixLocation, mvp, normalMatrix
                )
            }
        }
        // 第二遍：把已体素化部件的原始面片再画一遍（补回半透明像素）
        if (solidLayerEnabled) {
            GLES20.glDepthMask(false)
            GLES20.glDepthFunc(GLES20.GL_LESS)
            drawMeshes(mvpBase, modelBase, capeOnly) { mesh, mvp, normalMatrix ->
                if (!capeOnly && mesh.solidLayer != null) {
                    mesh.draw(
                        positionLocation, texCoordLocation, normalLocation, lightMixLocation,
                        mvpMatrixLocation, normalMatrixLocation, mvp, normalMatrix
                    )
                }
            }
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            GLES20.glDepthMask(true)
        }
    }

    /** 遍历绘制顺序里的全部网格（capeOnly 过滤材质后交给 block）。 */
    private fun drawMeshes(
        mvpBase: FloatArray,
        modelBase: FloatArray,
        capeOnly: Boolean,
        block: (GltfMesh, FloatArray, FloatArray) -> Unit
    ) {
        val normalMatrix = FloatArray(16)
        for (node in drawOrder) {
            if (node.meshes.isEmpty()) {
                continue
            }
            Matrix.multiplyMM(tempMatrix, 0, mvpBase, 0, node.worldMatrix, 0)
            Matrix.multiplyMM(normalMatrix, 0, modelBase, 0, node.worldMatrix, 0)
            for (mesh in node.meshes) {
                if ((mesh.materialName == CAPE_MATERIAL) != capeOnly) {
                    continue
                }
                block(mesh, tempMatrix, normalMatrix)
            }
        }
    }

    /**
     * 用皮肤像素重建全部体素化第二层（仅渲染线程调用，皮肤纹理更新时触发）。
     * [pixels] 为 ARGB 行主序像素，[bitmapWidth] 为位图宽度（归一化后恒为 64）。
     */
    fun rebuildSolidLayers(pixels: IntArray, bitmapWidth: Int) {
        for (node in nodes) {
            for (mesh in node.meshes) {
                val def = mesh.layerDefinition ?: continue
                val layer = mesh.solidLayer ?: SolidSkinLayer().also { mesh.solidLayer = it }
                layer.rebuild(mesh.boundsMin, mesh.boundsMax, mesh.name.orEmpty(), def, pixels, bitmapWidth)
            }
        }
    }

    fun resetGpuResources() {
        for (node in nodes) {
            node.meshes.forEach {
                it.resetGpuResources()
                it.solidLayer?.resetGpuResources()
            }
        }
    }

    // ---- 姿势与绘制辅助 ----

    /**
     * ★ 1.6.6：重新计算整棵骨骼树的 worldMatrix。
     *
     * <p><b>为什么必须暴露这个</b>：程序化动画（{@link GltfPose#apply}）改的是
     * {@code localMatrix}，但绘制用的是 {@code worldMatrix}
     * （{@link #computeWorldRecursive} 累积出来的）。
     * {@code update()} 里只在 clip 采样后算一次 worldMatrix，
     * 之后 proc 再改 localMatrix 就**完全不影响画面** ——
     * 这正是「公式全对、动作全错」的根因。
     *
     * <p>所以 proc 改完姿态必须调一次这个。
     */
    /**
     * ★★★ 1.6.6：**绕过层级继承**，直接用给定的节点矩阵覆盖 worldMatrix。
     *
     * <h2>为什么需要这个</h2>
     * FCL 的 {@code PlayerModel} 是**平级**模型：每个部件（头/身/臂/腿/披风）
     * 各自持有 pos 与 rotation，{@code drawPart()} 用
     * {@code wrapper × T(pos) × Rx × Ry × Rz} 独立算矩阵 —— **部件之间没有继承**。
     *
     * <p>QCL 的 glTF 是**层级**的（Orbit → Body → Head/Arm/Cape，腿是 Body 兄弟）。
     * 之前我用「局部 = inv(父) × 绝对」去近似，边界情况（比如 Body 大角度前倾
     * 同时手臂高举）会算歪 —— 实测挥手时手摸到脑袋、举手跑时手臂穿头。
     *
     * <p>现在改成**完全照 FCL**：跳过层级，直接给每个部件写绝对矩阵。
     * 这就是 FCL 的做法，不存在近似误差。
     */
    fun applyFlatWorld(writer: (Node, FloatArray) -> Unit) {
        for (n in nodes) {
            writer(n, n.worldMatrix)
        }
    }

    fun recomputeWorld() {
        computeWorldMatrices()
    }

    private fun computeWorldMatrices() {
        for (root in rootNodes) {
            computeWorldRecursive(root, IDENTITY_MATRIX)
        }
    }

    private fun computeWorldRecursive(node: Node, parent: FloatArray) {
        Matrix.multiplyMM(node.worldMatrix, 0, parent, 0, node.localMatrix, 0)
        for (child in node.children) {
            computeWorldRecursive(child, node.worldMatrix)
        }
    }

    // ---- 解析 ----

    private fun parse(root: JSONObject, buffer: ByteArray, isSlim: Boolean) {
        val views = root.getJSONArray("bufferViews")
        val accessors = root.getJSONArray("accessors")
        val meshesJson = root.getJSONArray("meshes")
        val materialsJson = root.getJSONArray("materials")
        val nodesJson = root.getJSONArray("nodes")

        // 节点 TRS 与 mesh 引用
        for (i in 0 until nodesJson.length()) {
            val json = nodesJson.getJSONObject(i)
            val node = Node(json.optString("name"))
            nodes.add(node)
            json.optJSONArray("translation")?.let {
                node.restTranslation[0] = it.getDouble(0).toFloat() * UNIT_TO_PIXEL
                node.restTranslation[1] = it.getDouble(1).toFloat() * UNIT_TO_PIXEL
                node.restTranslation[2] = it.getDouble(2).toFloat() * UNIT_TO_PIXEL
            }
            json.optJSONArray("rotation")?.let {
                // GLTF 四元数组序 (x, y, z, w)
                node.restRotation = Quat(
                    it.getDouble(3).toFloat(),
                    it.getDouble(0).toFloat(),
                    it.getDouble(1).toFloat(),
                    it.getDouble(2).toFloat()
                )
            }
            json.optJSONArray("scale")?.let {
                node.restScale[0] = it.getDouble(0).toFloat()
                node.restScale[1] = it.getDouble(1).toFloat()
                node.restScale[2] = it.getDouble(2).toFloat()
            }
            if (json.has("mesh")) {
                node.meshes = parseMeshes(
                    meshesJson.getJSONObject(json.getInt("mesh")),
                    materialsJson,
                    accessors,
                    buffer,
                    views,
                    isSlim
                )
            }
        }
        // 层级
        for (i in nodes.indices) {
            nodesJson.getJSONObject(i).optJSONArray("children")?.let { children ->
                for (j in 0 until children.length()) {
                    nodes[i].children.add(nodes[children.getInt(j)])
                }
            }
        }
        root.getJSONArray("scenes").getJSONObject(0).getJSONArray("nodes").let { roots ->
            for (i in 0 until roots.length()) {
                rootNodes.add(nodes[roots.getInt(i)])
            }
        }

        // 烘焙动画（跳过无通道的空 clip）
        root.optJSONArray("animations")?.let { animations ->
            for (i in 0 until animations.length()) {
                parseClip(animations.getJSONObject(i), accessors, buffer, views)?.let { clips.add(it) }
            }
        }

        // rest 局部矩阵 → 部件抬高 → 绘制顺序 → 以原点为中心 → 运行时姿势初始化
        nodes.forEach { it.rebuildLocalMatrix() }
        // ★ 照 FCL：抬起走 applyUpperBodyLift()（内部会记 appliedLift），
        //   这样运行时再切 `upperBodySeparated` 才知道该加减多少。
        applyUpperBodyLift()
        collectDrawOrder(rootNodes)
        centerModel()
        nodes.forEach { it.resetPose() }
    }

    private fun parseMeshes(
        meshJson: JSONObject,
        materialsJson: JSONArray,
        accessors: JSONArray,
        buffer: ByteArray,
        views: JSONArray,
        isSlim: Boolean
    ): List<GltfMesh> {
        val result = ArrayList<GltfMesh>()
        val primitives = meshJson.getJSONArray("primitives")
        for (i in 0 until primitives.length()) {
            val prim = primitives.getJSONObject(i)
            val attributes = prim.getJSONObject("attributes")
            val positions = readFloatAccessor(accessors, attributes.getInt("POSITION"), buffer, views)
            val uvs = readFloatAccessor(accessors, attributes.getInt("TEXCOORD_0"), buffer, views)
            // 预缩放到像素单位
            for (k in positions.indices) {
                positions[k] *= UNIT_TO_PIXEL
            }
            val mesh = GltfMesh(
                meshJson.optString("name"),
                materialsJson.getJSONObject(prim.getInt("material")).optString("name"),
                positions,
                uvs,
                readIndices(accessors, prim.getInt("indices"), buffer, views)
            )
            if (mesh.name?.endsWith("_Layer") == true) {
                mesh.layerDefinition = layerDefinition(mesh.name, isSlim)
            }
            for (k in 0 until 3) {
                var axisMin = Float.MAX_VALUE
                var axisMax = -Float.MAX_VALUE
                for (v in k until positions.size step 3) {
                    axisMin = minOf(axisMin, positions[v])
                    axisMax = maxOf(axisMax, positions[v])
                }
                mesh.boundsMin[k] = axisMin
                mesh.boundsMax[k] = axisMax
            }
            result.add(mesh)
        }
        return result
    }

    private fun parseClip(
        clipJson: JSONObject,
        accessors: JSONArray,
        buffer: ByteArray,
        views: JSONArray
    ): GltfClip? {
        val channelsJson = clipJson.optJSONArray("channels") ?: return null
        if (channelsJson.length() == 0) {
            return null
        }
        val samplersJson = clipJson.getJSONArray("samplers")
        val channels = ArrayList<ClipChannel>()
        var duration = 0f
        for (i in 0 until channelsJson.length()) {
            val channel = channelsJson.getJSONObject(i)
            val sampler = samplersJson.getJSONObject(channel.getInt("sampler"))
            val times = readFloatAccessor(accessors, sampler.getInt("input"), buffer, views)
            val values = readFloatAccessor(accessors, sampler.getInt("output"), buffer, views)
            val target = channel.getJSONObject("target")
            val node = nodes[target.getInt("node")]
            when (target.getString("path")) {
                "translation" -> {
                    for (k in values.indices) {
                        values[k] *= UNIT_TO_PIXEL
                    }
                    channels.add(ClipChannel(node, times, values, null))
                }
                "rotation" -> {
                    // GLTF 四元数组序 (x, y, z, w)
                    val rotations = Array(times.size) { j ->
                        Quat(
                            values[j * 4 + 3], values[j * 4], values[j * 4 + 1], values[j * 4 + 2]
                        )
                    }
                    channels.add(ClipChannel(node, times, null, rotations))
                }
                else -> continue
            }
            for (t in times) {
                if (t > duration) {
                    duration = t
                }
            }
        }
        if (channels.isEmpty()) {
            return null
        }
        return GltfClip(clipJson.optString("name"), duration, channels)
    }

    /** 居中：按 rest 世界包围盒把模型平移到以原点为中心（对齐相机距离公式） */
    private fun centerModel() {
        computeWorldMatrices()
        val min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        val corner = FloatArray(4)
        val transformed = FloatArray(4)
        for (node in drawOrder) {
            for (mesh in node.meshes) {
                for (cx in 0 until 2) for (cy in 0 until 2) for (cz in 0 until 2) {
                    corner[0] = if (cx == 0) mesh.boundsMin[0] else mesh.boundsMax[0]
                    corner[1] = if (cy == 0) mesh.boundsMin[1] else mesh.boundsMax[1]
                    corner[2] = if (cz == 0) mesh.boundsMin[2] else mesh.boundsMax[2]
                    corner[3] = 1f
                    Matrix.multiplyMV(transformed, 0, node.worldMatrix, 0, corner, 0)
                    for (k in 0 until 3) {
                        min[k] = minOf(min[k], transformed[k])
                        max[k] = maxOf(max[k], transformed[k])
                    }
                }
            }
        }
        if (min[0] > max[0]) {
            return
        }
        val shiftX = -(min[0] + max[0]) / 2f
        val shiftY = -(min[1] + max[1]) / 2f
        val shiftZ = -(min[2] + max[2]) / 2f
        for (root in rootNodes) {
            root.restTranslation[0] += shiftX
            root.restTranslation[1] += shiftY
            root.restTranslation[2] += shiftZ
        }
        rootNodes.forEach { it.rebuildLocalMatrix() }
        computeWorldMatrices()
    }

    private fun collectDrawOrder(from: List<Node>) {
        for (node in from) {
            drawOrder.add(node)
            collectDrawOrder(node.children)
        }
    }

    companion object {
        /** 模型单位 = 1/16 MC 像素 */
        private const val UNIT_TO_PIXEL = 16f
        private const val CAPE_MATERIAL = "cape"
        private const val COMPONENT_FLOAT = 5126

        /**
         * 非腿部部件相对腿部的抬高量（像素）：抬高用于分隔腰部共面接缝防闪烁，
         * 但待机动画躯干下沉 0.64px、变体腿部前缘抬升 0.17px，取值过小会在动画中
         * 重新贴面——该值保证基础待机全程不接触，变体仅余瞬时擦过。
         */
        private const val UPPER_BODY_LIFT = 0.75f

        /** 整体抬高的非腿部部件节点（复刻 Axolotl 对该模型的校正） */
        private val LIFT_NODES = setOf("Head", "Right_Arm", "Left_Arm", "Body_2", "Body_Layer", "Cape")

        private val IDENTITY_MATRIX = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

        fun load(context: Context, assetPath: String, isSlim: Boolean): GltfModel {
            val text = context.assets.open(assetPath).use { stream ->
                stream.bufferedReader().readText()
            }
            val root = JSONObject(text)
            val buffer = decodeBuffer(root)
            val model = GltfModel()
            model.parse(root, buffer, isSlim)
            return model
        }

        /**
         * 第二层部件 UV 定义（[宽, 高, 深, u, v]，与 Minecraft 皮肤规范一致）；
         * slim 模型的手臂宽 3。
         */
        private fun layerDefinition(name: String, isSlim: Boolean): IntArray? = when (name) {
            "Hat_Layer" -> intArrayOf(8, 8, 8, 32, 0)
            "Body_Layer" -> intArrayOf(8, 12, 4, 16, 32)
            "Right_Leg_Layer" -> intArrayOf(4, 12, 4, 0, 32)
            "Left_Leg_Layer" -> intArrayOf(4, 12, 4, 0, 48)
            "Right_Arm_Layer" -> intArrayOf(if (isSlim) 3 else 4, 12, 4, 40, 32)
            "Left_Arm_Layer" -> intArrayOf(if (isSlim) 3 else 4, 12, 4, 48, 48)
            else -> null
        }

        /** 解码内嵌 base64 的 buffer（data:application/octet-stream;base64,...） */
        private fun decodeBuffer(root: JSONObject): ByteArray {
            val uri = root.getJSONArray("buffers").getJSONObject(0).getString("uri")
            require(uri.startsWith("data:") && uri.contains("base64,")) {
                "GltfModel: 仅支持内嵌 base64 buffer"
            }
            return Base64.decode(uri.substringAfter("base64,"), Base64.DEFAULT)
        }

        /** 读取 FLOAT accessor（支持 bufferView stride），返回扁平浮点数组 */
        private fun readFloatAccessor(
            accessors: JSONArray,
            index: Int,
            buffer: ByteArray,
            views: JSONArray
        ): FloatArray {
            val acc = accessors.getJSONObject(index)
            val view = views.getJSONObject(acc.getInt("bufferView"))
            val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val count = acc.getInt("count")
            if (acc.getInt("componentType") != COMPONENT_FLOAT) {
                throw IllegalStateException("GltfModel: 仅支持 FLOAT accessor")
            }
            val comp = componentCount(acc.getString("type"))
            val result = FloatArray(count * comp)
            val stride = view.optInt("byteStride", 0)
            if (stride == 0 || stride == comp * 4) {
                ByteBuffer.wrap(buffer, byteOffset, count * comp * 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asFloatBuffer()
                    .get(result)
            } else {
                val wrapped = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until count) {
                    wrapped.position(byteOffset + i * stride)
                    for (k in 0 until comp) {
                        result[i * comp + k] = wrapped.float
                    }
                }
            }
            return result
        }

        /** 读取索引 accessor（5121/5123/5125），统一转为 ShortArray（模型顶点数远小于 65536） */
        private fun readIndices(
            accessors: JSONArray,
            index: Int,
            buffer: ByteArray,
            views: JSONArray
        ): ShortArray {
            val acc = accessors.getJSONObject(index)
            val view = views.getJSONObject(acc.getInt("bufferView"))
            val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val count = acc.getInt("count")
            val wrapped = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
            return when (acc.getInt("componentType")) {
                5121 -> ShortArray(count) { i ->
                    wrapped.position(byteOffset + i)
                    wrapped.get().toInt().toShort()
                }
                5123 -> ShortArray(count) { i ->
                    wrapped.position(byteOffset + i * 2)
                    wrapped.short
                }
                5125 -> ShortArray(count) { i ->
                    wrapped.position(byteOffset + i * 4)
                    wrapped.int.toShort()
                }
                else -> throw IllegalStateException("GltfModel: 不支持的索引类型 ${acc.getInt("componentType")}")
            }
        }

        private fun componentCount(type: String): Int = when (type) {
            "SCALAR" -> 1
            "VEC2" -> 2
            "VEC3" -> 3
            "VEC4" -> 4
            else -> throw IllegalStateException("GltfModel: 不支持的 accessor 类型 $type")
        }

        private fun floatBuffer(data: FloatArray) =
            ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(data)
                .apply { position(0) }

        private fun shortBuffer(data: ShortArray) =
            ByteBuffer.allocateDirect(data.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .put(data)
                .apply { position(0) }
    }
}
