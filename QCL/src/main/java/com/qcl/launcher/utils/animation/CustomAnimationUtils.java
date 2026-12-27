package com.qcl.launcher.utils.animation;

import android.content.Context;
import android.view.View;
import android.animation.ValueAnimator;
import android.view.animation.AlphaAnimation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import com.qcl.launcher.launcher.MainActivity;

/* loaded from: classes2.dex */
public class CustomAnimationUtils {
    private static void show(View view, boolean fromLeft, boolean animate) {
        boolean entering = view.getVisibility() != View.VISIBLE;
        view.clearAnimation();
        view.setVisibility(View.VISIBLE);
        if (!entering || !animate || !ValueAnimator.areAnimatorsEnabled()) return;
        float distance = (fromLeft ? -8 : 8) * view.getResources().getDisplayMetrics().density;
        AnimationSet motion = new AnimationSet(true);
        motion.addAnimation(new AlphaAnimation(.74f, 1f));
        motion.addAnimation(new TranslateAnimation(distance, 0, 0, 0));
        motion.setInterpolator(new DecelerateInterpolator());
        motion.setDuration(150);
        view.startAnimation(motion);
    }

    private static void hide(View view) {
        view.clearAnimation();
        view.setVisibility(View.GONE);
    }

    public static void showViewFromLeft(View view, MainActivity mainActivity, Context context, boolean z) {
        show(view, true, mainActivity.isLoaded && z);
    }

    public static void hideViewToLeft(View view, MainActivity mainActivity, Context context, boolean z) {
        hide(view);
    }

    public static void showViewFromRight(View view, MainActivity mainActivity, Context context, boolean z) {
        show(view, false, mainActivity.isLoaded && z);
    }

    public static void hideViewToRight(View view, MainActivity mainActivity, Context context, boolean z) {
        hide(view);
    }

    public static void showViewFromLeft(View view, Context context, boolean z) {
        show(view, true, z);
    }

    public static void hideViewToLeft(View view, Context context, boolean z) {
        hide(view);
    }

    public static void showViewFromRight(View view, Context context, boolean z) {
        show(view, false, z);
    }

    public static void hideViewToRight(View view, Context context, boolean z) {
        hide(view);
    }
}
