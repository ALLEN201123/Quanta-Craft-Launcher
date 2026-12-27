package com.qcl.launcher.utils.ui;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.qcl.launcher.R;
import java.util.function.BooleanSupplier;

/** One controller per activity. Attach the three matching layouts together or use classic. */
public final class PhoneChrome {
    private final Activity activity;
    private final BooleanSupplier modelAllowed;

    public PhoneChrome(Activity activity, BooleanSupplier modelAllowed) {
        this.activity = activity;
        this.modelAllowed = modelAllowed;
    }

    public void mount(boolean useNew) {
        ViewGroup center = activity.findViewById(R.id.main_ui_host);
        if (center.getChildCount() != 0) return;
        LayoutInflater inflater = LayoutInflater.from(activity);
        if (useNew) {
            ViewGroup left = activity.findViewById(R.id.new_left_nav_host);
            ViewGroup right = activity.findViewById(R.id.new_right_panel_host);
            try {
                View home = inflater.inflate(R.layout.ui_main_new, center, false);
                View nav = inflater.inflate(R.layout.ui_main_new_left, left, false);
                View panel = inflater.inflate(R.layout.ui_main_new_right, right, false);
                center.addView(home);
                left.addView(nav);
                right.addView(panel);
                left.setVisibility(View.VISIBLE);
                right.setVisibility(View.VISIBLE);
                observe();
                return;
            } catch (RuntimeException error) {
                center.removeAllViews();
                left.removeAllViews();
                right.removeAllViews();
                left.setVisibility(View.GONE);
                right.setVisibility(View.GONE);
                android.util.Log.w("QCL", "Cannot show phone layout; falling back to classic", error);
            }
        }
        inflater.inflate(R.layout.ui_main, center, true);
    }

    public static void bindAction(Activity activity, boolean available) {
        TextView label = activity.findViewById(R.id.launch_label);
        View arrow = activity.findViewById(R.id.launch_arrow);
        if (label != null) {
            label.setText(arrow == null
                    ? (available ? R.string.launcher_button_launch : R.string.qcl_get_game)
                    : (available ? R.string.qcl_play_short : R.string.qcl_install_short));
        }
        if (arrow != null) {
            arrow.setBackgroundResource(available ? R.drawable.qcl_line_play : R.drawable.qcl_line_download);
            activity.findViewById(R.id.launcher_play_button)
                    .setContentDescription(activity.getString(available ? R.string.launcher_button_launch : R.string.qcl_get_game));
        }
    }

    private boolean atHome = true;

    private void observe() {
        View root = activity.findViewById(R.id.launcher_layout);
        View.OnLayoutChangeListener resize = (v,l,t,r,b,ol,ot,or,ob) -> applyChromeInsets();
        root.addOnLayoutChangeListener(resize);
        activity.findViewById(R.id.new_left_nav_host).addOnLayoutChangeListener(resize);
        activity.findViewById(R.id.new_right_panel_host).addOnLayoutChangeListener(resize);
        root.post(this::applyChromeInsets);
    }

    public void setChromePage(int id, boolean home) {
        ViewGroup rail = activity.findViewById(R.id.new_left_nav);
        if (rail == null) return; // Classic layout uses its own back bar.
        for (int i=0; i<rail.getChildCount(); i++) {
            View entry=rail.getChildAt(i);
            entry.setSelected(entry.getId()==id);
            entry.setTooltipText(entry.getContentDescription());
            if (entry.getId()==R.id.start_ui_home) {
                entry.setEnabled(!home);
                entry.setAlpha(home ? .42f : 1f);
            }
        }
        atHome=home;
        refreshHomeSpace();
    }

    private void applyChromeInsets() {
        View content=activity.findViewById(R.id.main_ui_container);
        View root=activity.findViewById(R.id.launcher_layout);
        View left=activity.findViewById(R.id.new_left_nav_host);
        View right=activity.findViewById(R.id.new_right_panel_host);
        View deck=activity.findViewById(R.id.new_right_root);
        if (content==null || left==null || right==null || deck==null || left.getWidth()==0) return;
        float px=activity.getResources().getDisplayMetrics().density;
        int width=Math.round(root.getWidth()/px), height=Math.round(root.getHeight()/px);
        if (width<=0 || height<=0) return;
        int desired=Math.round(px*PhoneLayout.deckWidth(width,
                Math.round(activity.getResources().getDimension(R.dimen.qcl_right_panel_width)/px)));
        if (deck.getLayoutParams().width!=desired) {
            ViewGroup.LayoutParams params=deck.getLayoutParams();
            params.width=desired;
            deck.setLayoutParams(params);
        }
        int end=right.getVisibility()==View.VISIBLE ? desired : 0;
        // Constrain the page itself: RelativeLayout children that align to an edge
        // must never measure or draw behind the independently overlaid rails.
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) content.getLayoutParams();
        if (margins.getMarginStart() != left.getWidth() || margins.getMarginEnd() != end) {
            margins.setMarginStart(left.getWidth());
            margins.setMarginEnd(end);
            content.setLayoutParams(margins);
        }
        float scale=activity.getResources().getConfiguration().fontScale;
        int size=PhoneLayout.avatar(height,scale);
        View badge=activity.findViewById(R.id.deck_header);
        badge.setVisibility(height>=320 && scale<1.45f ? View.VISIBLE : View.GONE);
        View face=activity.findViewById(R.id.avatar_plate);
        face.setVisibility(size==0 ? View.GONE : View.VISIBLE);
        if (size!=0 && face.getLayoutParams().height!=Math.round(px*size)) {
            ViewGroup.LayoutParams params=face.getLayoutParams();
            params.height=params.width=Math.round(px*size);
            face.setLayoutParams(params);
        }
        View model=activity.findViewById(R.id.account_model_container);
        View news=activity.findViewById(R.id.announcement_container);
        if (model!=null && news!=null) {
            boolean disabled=!modelAllowed.getAsBoolean();
            boolean little=width-Math.round((left.getWidth()+desired)/px)<370;
            model.setVisibility(disabled || (little && news.getVisibility()==View.VISIBLE) ? View.GONE : View.VISIBLE);
        }
    }

    public void refreshHomeSpace() {
        View tasks=activity.findViewById(R.id.download_panel_host);
        if (tasks==null) return;
        boolean show=atHome || tasks.getVisibility()==View.VISIBLE;
        activity.findViewById(R.id.new_right_panel_host).setVisibility(show ? View.VISIBLE : View.GONE);
        applyChromeInsets();
    }
}
