/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.app.Dialog
 *  android.content.Context
 *  android.content.Intent
 *  android.content.res.AssetManager
 *  android.graphics.Bitmap
 *  android.graphics.BitmapFactory
 *  android.net.Uri
 *  android.os.Bundle
 *  android.os.Handler
 *  android.os.Message
 *  android.text.method.LinkMovementMethod
 *  android.view.View
 *  android.view.View$OnClickListener
 *  android.widget.Button
 *  android.widget.ProgressBar
 *  android.widget.TextView
 *  android.widget.Toast
 *  androidx.annotation.NonNull
 */
package com.qcl.launcher.launcher.dialogs.account;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import com.qcl.launcher.auth.Account;
import com.qcl.launcher.auth.microsoft.MicrosoftLoginActivity;
import com.qcl.launcher.auth.microsoft.Msa;
import com.qcl.launcher.auth.yggdrasil.Texture;
import com.qcl.launcher.auth.yggdrasil.TextureType;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.skin.utils.Avatar;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

import com.qcl.launcher.R;
public class AddMicrosoftAccountDialog
extends Dialog
implements View.OnClickListener {
    private MainActivity activity;
    private OnMicrosoftAccountAddListener onMicrosoftAccountAddListener;
    private TextView accountSettingLink;
    private TextView helpLink;
    private TextView purchaseLink;
    private Button login;
    private Button cancel;
    private ProgressBar progressBar;
    private Account account;
    @SuppressLint(value={"HandlerLeak"})
    public final Handler handler = new Handler(){

        public void handleMessage(@NonNull Message msg) {
            super.handleMessage(msg);
        }
    };

    public AddMicrosoftAccountDialog(@NonNull Context context, MainActivity activity, OnMicrosoftAccountAddListener onMicrosoftAccountAddListener) {
        super(context);
        this.activity = activity;
        this.onMicrosoftAccountAddListener = onMicrosoftAccountAddListener;
        this.setContentView(R.layout.dialog_add_microsoft_account);
        this.setCancelable(false);
        this.init();
    }

    private void init() {
        this.accountSettingLink = (TextView)this.findViewById(R.id.setting_link);
        this.helpLink = (TextView)this.findViewById(R.id.help_link);
        this.purchaseLink = (TextView)this.findViewById(R.id.purchase_link);
        this.accountSettingLink.setMovementMethod(LinkMovementMethod.getInstance());
        this.helpLink.setMovementMethod(LinkMovementMethod.getInstance());
        this.purchaseLink.setMovementMethod(LinkMovementMethod.getInstance());
        this.login = (Button)this.findViewById(R.id.login_microsoft);
        this.cancel = (Button)this.findViewById(R.id.cancel_login_microsoft);
        // ★★★ 2026-10-06：原来的「登录」按钮直接走**设备码流程**。
        //   为什么改掉 WebView：内嵌 WebView 打开微软授权页在国内网络/部分机型上
        //   会被微软拦住（提示"此浏览器不安全"或直接空白），玩家根本登不上。
        //   设备码只要把 8 位码输进任意浏览器就行，不依赖 WebView，成功率高得多。
        //   注意：**不是再加一个按钮**（用户明确要求"直接整在那个登录上面"），
        //   而是让原来那个「登录」按钮就干这件事。
        this.progressBar = (ProgressBar)this.findViewById(R.id.login_progress);
        // ★★★【2026-10-07 恢复 1.4.7 的「登录转圈」】
        //   历史：10-06 登录改成「设备码」流程时，这个圈永远不会被隐藏、一直空转
        //        （用户反馈"下面一个圆圈一直转"）→ 当时把它**从布局里物理删掉了**。
        //   现在登录已经**改回 1.4.7 的独立全屏授权页**，这个圈的语义就恢复了：
        //        点「登录」→ 显示圈 + 隐藏按钮（见 login()）
        //        → 授权返回后再隐藏圈、显示按钮。
        //   ⇒ 布局里的 ProgressBar 已按 1.4.7 恢复；这里初始隐藏一次。
        if (this.progressBar != null) {
            this.progressBar.setVisibility(8);
        }
        this.login.setOnClickListener((View.OnClickListener)this);
        this.cancel.setOnClickListener((View.OnClickListener)this);
    }

    public void onClick(View v) {
        if (v == this.login) {
            // ★★★【2026-10-07 恢复 1.4.7 原实现】用户真机实测「设备码对话框」版不可用：
            //   在对话框里塞 WebView 导致（a）手指拖动被外层 ScrollView 抢走、页面滑不动，
            //   （b）WebView 里的账号/密码输入框在国产 ROM 上弹不出软键盘（字号 16px 阈值 +
            //   焦点在页面内部 + SPA 重建 DOM 后 focus 丢失），连试三版补丁都没解决。
            //   ★ 1.4.7 的做法是**独立全屏 Activity**（R.id.web_view 占满屏、沉浸式、无
            //     ScrollView 包裹、无按钮行）—— MicrosoftLoginActivity 与布局**至今未被改动过**
            //     （`git diff origin/1.4.7 HEAD -- MicrosoftLoginActivity.java` 为空），
            //     所以这里直接恢复原来的调用即可。
            Intent i = new Intent(this.getContext(), MicrosoftLoginActivity.class);
            Bundle bundle = new Bundle();
            bundle.putBoolean("fullscreen", this.activity.launcherSetting.fullscreen);
            i.putExtras(bundle);
            this.activity.startActivityForResult(i, 2000);
        }
        if (v == this.cancel) {
            this.dismiss();
        }
    }

    public void login(Intent intent) {
        Uri data = null;
        if (intent != null) {
            data = intent.getData();
        }
        if (data != null && data.getScheme().equals("ms-xal-" + com.qcl.launcher.auth.microsoft.OAuthClient.clientId()) && data.getHost().equals("auth")) {
            String error = data.getQueryParameter("error");
            String error_description = data.getQueryParameter("error_description");
            if (error != null) {
                if (!error_description.startsWith("The user has denied access to the scope requested by the client application")) {
                    Toast.makeText((Context)this.getContext(), (CharSequence)("Error: " + error + ": " + error_description), (int)0).show();
                }
            } else {
                String code = data.getQueryParameter("code");
                new Thread(() -> {
                    this.handler.post(() -> {
                        // ★ 2026-10-07：进度圈已按 1.4.7 恢复到布局里，这里显示它、隐藏按钮
                        //   （保留判空，防止布局被改时崩）
                        if (this.progressBar != null) this.progressBar.setVisibility(0);
                        this.login.setVisibility(8);
                        this.cancel.setEnabled(false);
                    });
                    try {
                        final Msa msa = new Msa(false, code);
                        if (msa.doesOwnGame) {
                            Bitmap skin;
                            Msa.MinecraftProfileResponse minecraftProfile = Msa.getMinecraftProfile(msa.tokenType, msa.mcToken);
                            Map<TextureType, Texture> map = Msa.getTextures(minecraftProfile).get();
                            Texture texture = map.get((Object)TextureType.SKIN);
                            if (texture == null) {
                                AssetManager manager = this.getContext().getAssets();
                                InputStream inputStream = manager.open("img/alex.png");
                                skin = BitmapFactory.decodeStream((InputStream)inputStream);
                            } else {
                                String u = texture.getUrl();
                                if (!u.startsWith("https")) {
                                    u = u.replaceFirst("http", "https");
                                }
                                URL url = new URL(u);
                                HttpURLConnection httpURLConnection = (HttpURLConnection)url.openConnection();
                                httpURLConnection.setDoInput(true);
                                httpURLConnection.connect();
                                InputStream inputStream = httpURLConnection.getInputStream();
                                skin = BitmapFactory.decodeStream((InputStream)inputStream);
                            }
                            this.handler.post(new Runnable(){

                                @Override
                                public void run() {
                                    String skinTexture = Avatar.bitmapToString(skin);
                                    // ★ 1.5.0：同时下载并保存披风（此前根本没拉过，披风永远是空）。
                                    //   下载失败返回 null，account.capeTexture 留空即可，不影响登录。
                                    String capeTexture = Account.downloadTextureAsBase64(map.get(TextureType.CAPE));
                                    AddMicrosoftAccountDialog.this.account = new Account(3, "", "", "mojang", "0", msa.mcName, msa.mcUuid, msa.mcToken, "00000000-0000-0000-0000-000000000000", msa.msRefreshToken, "", skinTexture);
                                    AddMicrosoftAccountDialog.this.account.capeTexture = capeTexture;
                                    AddMicrosoftAccountDialog.this.onMicrosoftAccountAddListener.onPositive(AddMicrosoftAccountDialog.this.account);
                                    AddMicrosoftAccountDialog.this.dismiss();
                                }
                            });
                        }
                    }
                    catch (Exception e) {
                        e.printStackTrace();
                    }
                    this.handler.post(() -> {
                        if (this.progressBar != null) this.progressBar.setVisibility(8);
                        this.login.setVisibility(0);
                        this.cancel.setEnabled(true);
                    });
                }).start();
            }
        }
    }

    public static interface OnMicrosoftAccountAddListener {
        public void onPositive(Account var1);
    }
}

