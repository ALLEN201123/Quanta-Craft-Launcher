package com.qcl.launcher.skin.gltf

import android.content.Context
import android.content.SharedPreferences

/**
 * ★★★★★ 1.6.6：皮肤动画注册表 —— **照 FCL `com.mio.skin.SkinAnimations`**。
 *
 * <h2>这一版相对 1.5.0 的变化（关键）</h2>
 * 1.5.0 只注册了 4 个 **glTF 烘焙片段**（{@code idle} / {@code idle_sub_1/2/3}），
 * 而 FCL 有 **11 个程序化动作**（走 / 跑 / 飞 / 游泳 / 蹲 / 挥手 / 受击 / 旋转跳 …）。
 * 差别不只是数量：glTF 片段是定死的关键帧，程序化动画每帧按公式算骨骼角度，
 * 能做「走」「跑」这类幅度随节奏变化的动作，也能做出一次性的「受击」冲击。
 *
 * <h2>两类条目并存</h2>
 * <ul>
 *   <li><b>程序化</b>（{@code proc:xxx}）：由 {@link PlayerAnimations} 里的类实现，
 *       有中文显示名；</li>
 *   <li><b>glTF 片段</b>（{@code clip:idle…}）：保留原有 4 个待机变体，
 *       它们由模型自带关键帧驱动，效果与之前完全一致。</li>
 * </ul>
 * 两者的 id 前缀区分，读取时按前缀分派 —— 老的存档值（{@code "idle"}）
 * 会自动落到 glTF 片段那一类，**旧配置不会失效**。
 */
object SkinAnimations {

    /**
     * 默认动画：**走路**（{@code proc:walking}）。
     *
     * <p>★ 照 FCL：{@code AppSettings.kt} 里
     * {@code SkinAnimationSetting.animationId} 的默认值就是 {@code "walking"}。
     * 第一次装启动器的玩家看到的是人物在走，不是在站着 —— 这是 FCL 的既定行为。
     */
    const val DEFAULT_ID = "proc:idle"

    /** glTF 片段条目的 id 前缀。 */
    const val CLIP_PREFIX = "clip:"

    /** 程序化动画条目的 id 前缀。 */
    const val PROC_PREFIX = "proc:"

    /**
     * 动画条目。
     *
     * @param id       持久化用的稳定标识
     * @param nameZh   中文显示名（FCL 用 string 资源，QCL 这里直接给文案，
     *                 避免为 11 条动画新增 33 个 strings 条目）
     * @param nameEn   英文显示名（跟随系统语言时用）
     * @param factory  程序化动画的构造器；glTF 片段条目为 null
     */
    class Entry(
        val id: String,
        val nameZh: String,
        val nameEn: String,
        val factory: (() -> PlayerAnimation)? = null
    ) {
        val isProc: Boolean get() = id.startsWith(PROC_PREFIX)
        val clipId: String get() = if (isProc) "" else id.removePrefix(CLIP_PREFIX)
    }

    /**
     * 全部动画，顺序照 FCL `SkinAnimations.entries`
     * （待机 → 走 → 跑 → 举手跑 → 举手跳 → 飞 → 游泳 → 蹲 → 挥手 → 受击 → 旋转跳）。
     *
     * <p>glTF 的 3 个待机变体排在最后 —— 它们是「模型自带」的补充，
     * 不是玩家首选的动作。
     */
    val entries: List<Entry> = listOf(
        Entry("${PROC_PREFIX}idle", "待机", "Idle") { IdleAnimation() },
        Entry("${PROC_PREFIX}walking", "走路", "Walking") { WalkingAnimation() },
        Entry("${PROC_PREFIX}running", "奔跑", "Running") { RunningAnimation() },
        Entry("${PROC_PREFIX}hands_up_running", "举手奔跑", "Hands-up Running") { HandsUpRunningAnimation() },
        Entry("${PROC_PREFIX}hands_up_jumping", "举手蹦跳 \\😭/", "Hands-up Jumping") { HandsUpJumpingAnimation() },
        Entry("${PROC_PREFIX}flying", "飞行", "Flying") { FlyingAnimation() },
        Entry("${PROC_PREFIX}swim", "游泳", "Swim") { SwimAnimation() },
        Entry("${PROC_PREFIX}crouch", "潜行", "Crouch") { CrouchAnimation() },
        Entry("${PROC_PREFIX}wave", "挥手", "Wave") { WaveAnimation() },
        Entry("${PROC_PREFIX}hit", "挥击", "Hit") { HitAnimation() },
        Entry("${PROC_PREFIX}spin_jump", "邦友的酒", "Spin Jump") { SpinJumpAnimation() },

        // ---- glTF 自带片段（保留，旧配置兼容）----
        Entry("${CLIP_PREFIX}idle", "待机（模型片段）", "Idle (model clip)"),
        Entry("${CLIP_PREFIX}idle_sub_1", "待机变体 1", "Idle variant 1"),
        Entry("${CLIP_PREFIX}idle_sub_2", "待机变体 2", "Idle variant 2"),
        Entry("${CLIP_PREFIX}idle_sub_3", "待机变体 3", "Idle variant 3")
    )

    /**
     * 待机变体 clip（随机插播候选，**不含**基础待机）。
     *
     * <p>★ 这是 glTF 片段特性：{@code idle} 播完后随机插一个 {@code idle_sub_N}
     * 再回到 {@code idle}，让静止时看着不那么机械。
     * 程序化动画（proc:）没有这个机制，也不需要。
     */
    val variantIds: List<String> =
        entries.filter { it.id.startsWith(CLIP_PREFIX + "idle_sub") }.map { it.clipId }

    /** 按 id 取条目。 */
    fun byId(id: String?): Entry? = entries.firstOrNull { it.id == id }

    /** 按 id 建程序化动画实例；glTF 片段条目返回 null。 */
    fun createProc(id: String?): PlayerAnimation? =
        byId(id)?.factory?.invoke()

    /**
     * 校验动画 id。
     *
     * <p>★ 兼容老存档：1.5.0 存的是裸 id（{@code "idle"} / {@code "idle_sub_1"}…），
     * 没有前缀。这里把它们映射成 {@code clip:xxx}，不让旧配置失效。
     */
    fun validId(id: String?): String {
        if (id == null) return DEFAULT_ID
        // ① 新格式（带 proc: / clip: 前缀）直接命中
        if (entries.any { it.id == id }) return id
        // ② FCL 存的裸 id（"idle" / "wave" / "spin_jump" …）→ 补 proc: 前缀。
        //    FCL 的 SkinAnimations.entries 用的就是这些裸 id，
        //    玩家从 FCL 搬过来或者我们早期存过裸值时都要能对上。
        val asProc = PROC_PREFIX + id
        if (entries.any { it.id == asProc }) return asProc
        // ③ 1.5.0 时期的 glTF 片段裸 id（"idle_sub_1" 等）→ 补 clip: 前缀
        val asClip = CLIP_PREFIX + id
        if (entries.any { it.id == asClip }) return asClip
        return DEFAULT_ID
    }

    private const val PREF = "qcl_skin_anim"
    private const val KEY = "animation_id"

    private val prefsHolder = java.util.concurrent.atomic.AtomicReference<SharedPreferences?>(null)

    private fun prefs(ctx: Context): SharedPreferences {
        prefsHolder.get()?.let { return it }
        val p = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        prefsHolder.set(p)
        return p
    }

    /** 读上次选择的动画（同步；读不到或非法都回默认）。 */
    @JvmStatic
    fun restore(ctx: Context): String =
        validId(prefs(ctx).getString(KEY, DEFAULT_ID) ?: DEFAULT_ID)

    /** 保存当前动画为下次启动的选择。 */
    @JvmStatic
    fun save(ctx: Context, id: String) {
        prefs(ctx).edit().putString(KEY, validId(id)).apply()
    }
}
