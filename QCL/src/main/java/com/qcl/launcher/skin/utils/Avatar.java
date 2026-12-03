package com.qcl.launcher.skin.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Message;
import android.util.Base64;
import android.util.TypedValue;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;

/* loaded from: classes2.dex */
public class Avatar {

    /**
     * ★ 1.6.7：右侧头像是否显示「第二层皮肤」（帽子/外套那一圈）。
     *
     * <p>与主界面 3D 人物的「3D 皮肤层」开关联动 ——
     * 那边关掉后这里也少一层，与 FCL 行为一致。
     */
    /**
     * ★ 1.6.9：**固定为 true** —— 「头像帽子层」开关已从动作面板移除。
     *
     * <p>原因：FCL 的 {@code toAvatar} 本来就是无条件画两层的，那个开关
     * 是 1.6.7 多加的。玩家反馈「多一个没用的开关反而困惑」，
     * 所以收回成固定双层，只保留配色/质感。
     *
     * <p>字段保留（而不是删掉）是为了让 {@code composeAvatar} 的判空逻辑不变，
     * 也方便以后若真需要再加回来。
     */
    public static final boolean showHat = true;
    static final Handler handler = new Handler() { // from class: com.qcl.launcher.skin.utils.Avatar.1
        @Override // android.os.Handler
        public void handleMessage(Message message) {
            super.handleMessage(message);
        }
    };

    public static void setAvatar(final String str, final ImageView imageView, final ImageView imageView2) {
        imageView.post(new Runnable() { // from class: com.qcl.launcher.skin.utils.Avatar$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                Avatar.lambda$setAvatar$1(str, imageView, imageView2);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static /* synthetic */ void lambda$setAvatar$1(String str, final ImageView imageView, final ImageView imageView2) {
        Bitmap stringToBitmap = stringToBitmap(str);
        Bitmap createBitmap = Bitmap.createBitmap(stringToBitmap, 8, 8, 8, 8, (Matrix) null, false);
        Bitmap createBitmap2 = Bitmap.createBitmap(stringToBitmap, 40, 8, 8, 8, (Matrix) null, false);
        Matrix matrix = new Matrix();
        float width = imageView.getWidth() / 8;
        Matrix matrix2 = new Matrix();
        float width2 = imageView2.getWidth() / 8;
        matrix.postScale(width, width);
        final Bitmap createBitmap3 = Bitmap.createBitmap(createBitmap, 0, 0, 8, 8, matrix, false);
        matrix2.postScale(width2, width2);
        final Bitmap createBitmap4 = Bitmap.createBitmap(createBitmap2, 0, 0, 8, 8, matrix2, false);
        handler.post(new Runnable() { // from class: com.qcl.launcher.skin.utils.Avatar$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                Avatar.lambda$setAvatar$0(imageView, createBitmap3, imageView2, createBitmap4);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static /* synthetic */ void lambda$setAvatar$0(ImageView imageView, Bitmap bitmap, ImageView imageView2, Bitmap bitmap2) {
        imageView.setImageBitmap(bitmap);
        imageView2.setImageBitmap(bitmap2);
    }

    public static void setAvatarFromSkin(final Bitmap bitmap, final ImageView imageView, final ImageView imageView2) {
        if (bitmap == null || imageView == null || imageView2 == null) {
            return;
        }
        imageView.post(new Runnable() { // from class: com.qcl.launcher.skin.utils.Avatar$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                Avatar.lambda$setAvatarFromSkin$2(bitmap, imageView, imageView2);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static /* synthetic */ void lambda$setAvatarFromSkin$2(Bitmap bitmap, ImageView imageView, ImageView imageView2) {
        try {
            Bitmap createBitmap = Bitmap.createBitmap(bitmap, 8, 8, 8, 8, (Matrix) null, false);
            Bitmap createBitmap2 = Bitmap.createBitmap(bitmap, 40, 8, 8, 8, (Matrix) null, false);
            Matrix matrix = new Matrix();
            matrix.postScale(imageView.getWidth() / 8.0f, imageView.getHeight() / 8.0f);
            Matrix matrix2 = new Matrix();
            matrix2.postScale(imageView2.getWidth() / 8.0f, imageView2.getHeight() / 8.0f);
            imageView.setImageBitmap(Bitmap.createBitmap(createBitmap, 0, 0, 8, 8, matrix, false));
            imageView2.setImageBitmap(Bitmap.createBitmap(createBitmap2, 0, 0, 8, 8, matrix2, false));
        } catch (Throwable th) {
            th.printStackTrace();
        }
    }

    /**
     * ★★★★★ 1.6.7：**照 FCL `TexturesLoader.toAvatar` 重新合成头像**。
     *
     * <h2>为什么重写</h2>
     * 旧实现把脸层和帽层拆成两个 ImageView 分别贴图：
     * <pre>
     *   account_skin_face  ← (8,8,8,8)   脸
     *   account_skin_hat   ← (40,8,8,8)  帽子层
     * </pre>
     * 两层都是 64dp 的独立 View 叠放，帽子层那张图是「透明底 + 帽子像素」，
     * 一旦缩放尺寸或对齐差一点就完全看不见 —— 表现出来就是
     * **右侧头像只有一张脸、没有第二层皮肤**。
     *
     * <p>FCL 的做法（`TexturesLoader.java` L381-399）是**合成到一张 Bitmap**：
     * <pre>
     *   脸层：从 (8,8) 起 8×8，内缩 faceOffset 画进中心
     *   帽层：从 (40,8) 起 8×8，**铺满整张图**（Rect 0,0 → pixelSize,pixelSize）
     *   两者用同一个 Paint 叠在同一个 Canvas 上
     * </pre>
     * 这样帽子层的 alpha 天然盖在脸上，不需要对齐两个 View。
     *
     * @param skin      归一化后的皮肤位图（64×64）
     * @param pixelSize 目标头像边长（像素）
     * @return 合成好的头像；skin 为空时返回 null
     */
    public static Bitmap composeAvatar(Bitmap skin, int pixelSize) {
        if (skin == null || pixelSize <= 0) {
            return null;
        }
        try {
            // ★★★★★ 1.7.0：**照 FCL `TexturesLoader.toAvatar` 的分层画法** ——
            //   这才是"双层质感"的来源。
            //
            //   关键在**脸要内缩**：
            //     脸层：(8,8) 起 8×8 → 画到 [faceOffset, pixelSize-faceOffset]，
            //           四周留出那一圈空隙；
            //     帽层：(40,8) 起 8×8 → **铺满整个框** [0, 0, pixelSize, pixelSize]。
            //   于是视觉上就是「外圈一层帽子、里面一张脸」，两层分明。
            //
            //   ⚠️ 如果两层都铺满（电脑端 avatar.js 那种），帽子会完全盖住脸，
            //      看起来就只剩一层，**双层质感全没了**。
            //
            //   关闭帽层时脸仍然保持内缩吗？不 —— 那种情况外框会"缩水一圈"。
            //   所以关闭时让脸铺满，保证按钮前后头像大小一致。
            final float faceOffset = showHat
                    ? (float) Math.round(pixelSize / 18.0)   // FCL 原值：内缩 1/18
                    : 0f;
            final float scaleFactor = skin.getWidth() / 64.0f;
            final int faceSize = Math.round(8 * scaleFactor);
            final int faceEnd = faceSize * 2;
            final int hatSrcX = Math.round(40 * scaleFactor);

            Bitmap out = Bitmap.createBitmap(pixelSize, pixelSize, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(out);

            // 关掉平滑/抗锯齿：MC 皮肤是像素画，插值只会糊
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setFilterBitmap(false);
            paint.setAntiAlias(false);
            paint.setDither(false);

            // ① 脸层（内缩，四周留出帽子层的位置）
            final float innerEnd = pixelSize - faceOffset;
            canvas.drawBitmap(skin,
                    new android.graphics.Rect(faceSize, faceSize, faceEnd, faceEnd),
                    new android.graphics.RectF(faceOffset, faceOffset, innerEnd, innerEnd),
                    paint);

            // ② 帽层（铺满整框，叠在脸的四周）
            final boolean hasHat = skin.getWidth() >= 64 && skin.getHeight() >= 64;
            if (hasHat && showHat) {
                canvas.drawBitmap(skin,
                        new android.graphics.Rect(hatSrcX, faceSize, hatSrcX + faceSize, faceEnd),
                        new android.graphics.RectF(0f, 0f, pixelSize, pixelSize),
                        paint);
            }

            return out;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }

    /**
     * ★ 1.6.7：把合成好的头像直接设到「脸」那个 ImageView 上，并隐藏「帽」那个。
     *
     * <p>这样调用方不用改布局，也不会出现两个 View 对不齐的问题。
     */
    public static void applyComposedAvatar(final Bitmap skin,
                                           final ImageView faceView,
                                           final ImageView hatView) {
        if (faceView == null) {
            return;
        }
        // ★★★ 1.6.7：**记下上次算好的尺寸**，重画时直接复用。
        //
        //   为什么：`faceView.getWidth()` 在下面这些时刻会返回 0 ——
        //     · 动作面板的 Dialog 正盖在主界面上（View 被遮挡/未 attach）
        //     · 刚从别的页面切回来，还没走完一次 layout
        //   而 getWidth()==0 时合成的图是 0×0，setImageBitmap 后就是一片空白，
        //   表现出来正是「在面板里关掉帽子层，右侧头像没有立刻刷新」。
        //
        //   所以：第一次算到的尺寸缓存起来，之后重画一律用它。
        faceView.post(new Runnable() {
            @Override
            public void run() {
                int w = faceView.getWidth();
                if (w > 0) {
                    lastAvatarSize = w;
                }
                int size = lastAvatarSize > 0 ? lastAvatarSize
                        : Math.round(TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP, 64,
                                faceView.getResources().getDisplayMetrics()));
                Bitmap composed = composeAvatar(skin, size);
                if (composed != null) {
                    faceView.setImageBitmap(composed);
                    // 立刻让 ImageView 重绘，别等下一帧（否则肉眼看到"没刷新"）
                    faceView.invalidate();
                }
                if (hatView != null) {
                    hatView.setImageDrawable(null);
                    hatView.invalidate();
                }
            }
        });
    }

    /** ★ 1.6.7：上次合成用的边长（像素）。见 applyComposedAvatar 的说明。 */
    private static volatile int lastAvatarSize = 0;

    public static Bitmap stringToBitmap(String str) {
        try {
            byte[] decode = Base64.decode(str, 0);
            return BitmapFactory.decodeByteArray(decode, 0, decode.length);
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public static String bitmapToString(Bitmap bitmap) {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, byteArrayOutputStream);
        return Base64.encodeToString(byteArrayOutputStream.toByteArray(), 0);
    }

    public static Bitmap getBitmapFromRes(Context context, int i) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inTargetDensity = new TypedValue().density;
        options.inScaled = false;
        return BitmapFactory.decodeResource(context.getResources(), i, options);
    }
}
