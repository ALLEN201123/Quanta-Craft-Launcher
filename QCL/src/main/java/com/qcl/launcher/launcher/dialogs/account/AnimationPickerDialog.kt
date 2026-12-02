package com.qcl.launcher.launcher.dialogs.account

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.qcl.launcher.skin.gltf.SkinAnimations
import com.qcl.launcher.utils.convert.ConvertUtils

/**
 * ★ 1.6.6：3D 人物动画选择弹窗 —— **照 FCL `com.mio.skin.AnimationDialog`**。
 *
 * <h2>为什么要有它</h2>
 * FCL 在主界面**双指点击人物**会弹出这个窗口，列出全部 11 个动作供玩家选；
 * QCL 之前只能在「设置 → 外观」的下拉里选，而且只有 4 个 glTF 待机片段。
 *
 * <h2>条目来源</h2>
 * 全部来自 {@link SkinAnimations#entries}，名称也直接用它给的文案
 * （「待机 / 走路 / 奔跑 / 举手奔跑 / 举手蹦跳 \😭/ / 飞行 / 游泳 / 潜行 /
 * 挥手 / 挥击 / 邦友的酒」），与 FCL 完全一致 ——
 * 特别是最后那个「邦友的酒」（FCL 里 {@code animation_spin_jump} 的中文名），
 * 不叫「旋转跳」。
 *
 * <h2>为什么用代码建视图</h2>
 * 避免为一个弹窗新增 layout + item layout 两份 XML，
 * 也避免和既有 48 处 `new AlertDialog.Builder(context)` 的主题属性打架。
 */
object AnimationPickerDialog {

    /** ★ Java 侧可实现的回调（Kotlin 的 (String)->Unit 在 Java 里不好写字面量）。 */
    fun interface OnPick {
        fun onPick(id: String)
    }

    /**
     * 弹出动画选择窗。
     *
     * @param ctx     上下文
     * @param current 当前动画 id（用于高亮）
     * @param onPick  选中回调（返回新 id）
     */
    @JvmStatic
    fun show(
        ctx: Context,
        current: String?,
        solidLayerOn: Boolean,
        onPick: OnPick,
        onSolidLayerToggle: ((Boolean) -> Unit)? = null,
        avatarHatOn: Boolean = true,
        onAvatarHatToggle: ((Boolean) -> Unit)? = null
    ) {
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val valid = SkinAnimations.validId(current)

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(4))
        }

        // ★ 1.6.6：3D 皮肤层开关（照 FCL AnimationDialog 的 solidLayerSwitch）。
        //
        //   FCL 的弹窗顶部有一个「3D 皮肤层」开关，关掉后第二层（帽子/外套/裤腿）
        //   会回落成零厚度面片，性能差的手机会明显更流畅。
        //   QCL 的 SkinRenderer 早就有 solidLayerEnabled 这个属性，
        //   但一直没有 UI 入口 —— 玩家没法关。这里补上。
        run {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = rowBackground(ctx, false)
            }
            val label = TextView(ctx).apply {
                text = "3D 皮肤层"
                textSize = 14f
                setTextColor(textPrimary(ctx))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(label)

            val sw = android.widget.Switch(ctx).apply {
                isChecked = solidLayerOn
                setOnCheckedChangeListener { _, checked ->
                    onSolidLayerToggle?.invoke(checked)
                }
            }
            row.addView(sw)

            box.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6); bottomMargin = dp(6) })
        }

        // ★ 1.6.7：右侧账号头像的「帽子层」开关。
        //
        //   为什么单独一个开关：2D 头像和 3D 模型的第二层是**两件独立的东西** ——
        //   FCL 的 toAvatar 里帽层是无条件画的，跟 3D 皮肤层开关毫无关系。
        //   但玩家有时就是想让头像干净一点，所以给一个独立开关。
        run {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = rowBackground(ctx, false)
            }
            val label = TextView(ctx).apply {
                text = "头像帽子层"
                textSize = 14f
                setTextColor(textPrimary(ctx))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(label)

            val sw = android.widget.Switch(ctx).apply {
                isChecked = avatarHatOn
                setOnCheckedChangeListener { _, checked ->
                    onAvatarHatToggle?.invoke(checked)
                }
            }
            row.addView(sw)

            box.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6); bottomMargin = dp(6) })
        }

        SkinAnimations.entries.forEach { entry ->
            val selected = entry.id == valid

            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                isClickable = true
                isFocusable = true
                background = rowBackground(ctx, selected)
            }

            val name = TextView(ctx).apply {
                text = entry.nameZh
                textSize = 14f
                setTextColor(if (selected) 0xFF5B8DEF.toInt() else textPrimary(ctx))
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            }
            row.addView(name)

            if (selected) {
                // 选中打勾（照 FCL 的 check 图标语义）
                val check = TextView(ctx).apply {
                    text = "✓"
                    textSize = 15f
                    setTextColor(0xFF5B8DEF.toInt())
                }
                row.addView(check)
            }

            row.setOnClickListener {
                onPick.onPick(entry.id)
                // 关窗靠 dialog 引用，下面捕获
                pendingDismiss?.invoke()
            }

            box.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) })
        }

        val scroll = ScrollView(ctx).apply { addView(box) }

        val dialog = AlertDialog.Builder(ctx)
            .setTitle("人物动作")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .create()
        pendingDismiss = { dialog.dismiss() }
        dialog.show()
    }

    /** 当前弹窗的关闭动作（条目点击后调用）。 */
    private var pendingDismiss: (() -> Unit)? = null

    /** 条目底色：选中用主题蓝半透明，其余透明；圆角 10dp（与全站卡片一致）。 */
    private fun rowBackground(ctx: Context, selected: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (10 * ctx.resources.displayMetrics.density)
            val fill: Int = if (selected) 0x245B8DEF else Color.TRANSPARENT
            setColor(fill)
        }

    /** 跟随昼夜的文字主色。 */
    private fun textPrimary(ctx: Context): Int {
        val tv = android.util.TypedValue()
        return if (ctx.theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)) {
            if (tv.resourceId != 0) {
                androidx.core.content.ContextCompat.getColor(ctx, tv.resourceId)
            } else {
                tv.data
            }
        } else {
            0xFFE8EAEF.toInt()
        }
    }
}
