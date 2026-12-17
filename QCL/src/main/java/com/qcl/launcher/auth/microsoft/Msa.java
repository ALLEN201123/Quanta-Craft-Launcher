package com.qcl.launcher.auth.microsoft;

import static java.net.HttpURLConnection.HTTP_NOT_FOUND;

import android.os.Build;
import android.util.*;

import androidx.annotation.RequiresApi;

import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import com.qcl.launcher.auth.AuthenticationException;
import com.qcl.launcher.auth.yggdrasil.Texture;
import com.qcl.launcher.auth.yggdrasil.TextureType;
import com.qcl.launcher.utils.gson.JsonUtils;
import com.qcl.launcher.utils.gson.tools.TolerableValidationException;
import com.qcl.launcher.utils.gson.tools.Validation;
import com.qcl.launcher.utils.io.HttpRequest;
import com.qcl.launcher.utils.io.NetworkUtils;
import com.qcl.launcher.utils.io.ResponseCodeException;

import java.io.*;
import java.net.*;
import java.util.*;

import net.kdt.pojavlaunch.utils.Tools;

import org.json.*;

public class Msa {
    private static final String authTokenUrl = "https://login.live.com/oauth20_token.srf";
    private static final String xblAuthUrl = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String xstsAuthUrl = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String mcLoginUrl = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String mcProfileUrl = "https://api.minecraftservices.com/minecraft/profile";

    public String msRefreshToken;
    public String mcName;
    public String mcToken;
    public String mcUuid;
    public String tokenType;
    public boolean doesOwnGame;

    public Msa(boolean isRefresh, String authCode) throws IOException, JSONException {
        acquireAccessToken(isRefresh, authCode);
    }

    public void acquireAccessToken(boolean isRefresh, String authcode) throws IOException, JSONException {

        URL url = new URL(authTokenUrl);
        Log.i("MicroAuth", "isRefresh=" + isRefresh + " (authCode 不打印，含凭据)");
        Map<Object, Object> data = new HashMap<>();

        data.put("client_id", OAuthClient.clientId());
        data.put(isRefresh ? "refresh_token" : "code", authcode);
        data.put("grant_type", isRefresh ? "refresh_token" : "authorization_code");
        data.put("redirect_url", "https://login.live.com/oauth20_desktop.srf");
        data.put("scope", "service::user.auth.xboxlive.com::MBI_SSL");

        String req = ofFormData(data);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setRequestProperty("charset", "utf-8");
        conn.setRequestProperty("Content-Length", Integer.toString(req.getBytes("UTF-8").length));
        conn.setRequestMethod("POST");
        conn.setUseCaches(false);
        conn.setDoInput(true);
        conn.setDoOutput(true);
        conn.connect();
        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes("UTF-8"));
        }
        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            msRefreshToken = jo.getString("refresh_token");
            // ★ 不打印 access_token（令牌入日志＝账号可被冒用；日志窗还支持复制/分享，风险被放大）
            Log.i("MicroAuth", "获取到 Acess Token（内容不打印）");
            acquireXBLToken(jo.getString("access_token"));
        }else{
            throwResponseError(conn);
        }

    }

    private void acquireXBLToken(String accessToken) throws IOException, JSONException {

        URL url = new URL(xblAuthUrl);

        Map<Object, Object> data = new HashMap<>();
        Map<Object, Object> properties = new HashMap<>();
        properties.put("AuthMethod", "RPS");
        properties.put("SiteName", "user.auth.xboxlive.com");
        properties.put("RpsTicket", accessToken);
        data.put("Properties",properties);
        data.put("RelyingParty", "http://auth.xboxlive.com");
        data.put("TokenType", "JWT");
        String req = ofJSONData(data);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("charset", "utf-8");
        conn.setRequestProperty("Content-Length", Integer.toString(req.getBytes("UTF-8").length));
        conn.setRequestMethod("POST");
        conn.setUseCaches(false);
        conn.setDoInput(true);
        conn.setDoOutput(true);
        conn.connect();
        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes("UTF-8"));
        }
        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            // ★ 不打印 Xbl Token
            Log.i("MicroAuth","获取到 Xbl Token（内容不打印）");
            acquireXsts(jo.getString("Token"));
        }else{
            throwResponseError(conn);
        }
    }

    private void acquireXsts(String xblToken) throws IOException, JSONException {

        URL url = new URL(xstsAuthUrl);
        Map<Object, Object> data = new HashMap<>();
        Map<Object, Object> properties = new HashMap<>();
        properties.put("SandboxId", "RETAIL");
        properties.put("UserTokens",Collections.singleton(xblToken));
        data.put("Properties",properties);
        data.put("RelyingParty", "rp://api.minecraftservices.com/");
        data.put("TokenType", "JWT");
        String req = ofJSONData(data);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("charset", "utf-8");
        conn.setRequestProperty("Content-Length", Integer.toString(req.getBytes("UTF-8").length));
        conn.setRequestMethod("POST");
        conn.setUseCaches(false);
        conn.setDoInput(true);
        conn.setDoOutput(true);
        conn.connect();
        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes("UTF-8"));
        }

        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            String uhs = jo.getJSONObject("DisplayClaims").getJSONArray("xui").getJSONObject(0).getString("uhs");
            // ★ 不打印 XSTS Token 与 UHS
            Log.i("MicroAuth","获取到 Xbl Xsts（内容不打印）");
            acquireMinecraftToken(uhs,jo.getString("Token"));
        }else{
            throwResponseError(conn);
        }
    }

    private void acquireMinecraftToken(String xblUhs, String xblXsts) throws IOException, JSONException {

        URL url = new URL(mcLoginUrl);

        Map<Object, Object> data = new HashMap<>();
        data.put("identityToken", "XBL3.0 x=" + xblUhs + ";" + xblXsts);

        String req = ofJSONData(data);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("charset", "utf-8");
        conn.setRequestProperty("Content-Length", Integer.toString(req.getBytes("UTF-8").length));
        conn.setRequestMethod("POST");
        conn.setUseCaches(false);
        conn.setDoInput(true);
        conn.setDoOutput(true);
        conn.connect();
        try(OutputStream wr = conn.getOutputStream()) {
            wr.write(req.getBytes("UTF-8"));
        }

        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            // ★ 不打印 MC Token
            Log.i("MicroAuth","获取到 MC Token（内容不打印）");
            mcToken = jo.getString("access_token");
            tokenType = jo.getString("token_type");
            checkMcProfile(jo.getString("access_token"));
        }else{
            throwResponseError(conn);
        }
    }

    private void checkMcProfile(String mcAccessToken) throws IOException, JSONException {

        URL url = new URL(mcProfileUrl);

        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestProperty("Authorization", "Bearer " + mcAccessToken);
        conn.setUseCaches(false);
        conn.connect();

        if(conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
            String s= Tools.read(conn.getInputStream());
            Log.i("MicroAuth","profile:" + s);
            JSONObject jsonObject = new JSONObject(s);
            String name = (String) jsonObject.get("name");
            String uuid = (String) jsonObject.get("id");
            String uuidDashes = uuid .replaceFirst(
                "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)", "$1-$2-$3-$4-$5"
            );
            doesOwnGame = true;
            Log.i("MicroAuth","UserName = " + name);
            Log.i("MicroAuth","Uuid Minecraft = " + uuidDashes);
            mcName=name;
            mcUuid=uuidDashes;
        }else{
            Log.i("MicroAuth","It seems that this Microsoft Account does not own the game.");
            doesOwnGame = false;
            throwResponseError(conn);
        }
    }

    /**
     * ★★★★★ 2026-10-11：从 profile 里取出**当前激活皮肤**声明的模型变体。
     *
     * <p>返回值：{@code true} = 细手臂（slim / ALEX），{@code false} = 粗手臂（classic / STEVE），
     * <b>{@code null} = 服务端没给 variant</b>（此时调用方应保持本地已保存的选择，不要瞎猜）。
     *
     * <p>★ 为什么做成"从 profile 现取"而不是存静态字段：
     * 我先前用过一个静态字段 {@code LAST_SKIN_VARIANT} 来传递，
     * 但它会被**任何**一次 getTextures 调用覆盖（比如对话框刷新披风列表、另一个线程同步），
     * 于是拿到的变体可能属于**另一张皮肤** ⇒
     * 用户实测「他把苗条的手臂变成了史蒂夫的经典手臂」。
     * 现在直接从**同一次请求返回的那个 profile** 里取，值必然与皮肤数据配套，不存在竞态。
     */
    public static Boolean getActiveSkinSlim(MinecraftProfileResponse profile) {
        if (profile == null || profile.skins == null || profile.skins.isEmpty()) {
            return null;
        }
        MinecraftProfileResponseSkin picked = null;
        for (MinecraftProfileResponseSkin s : profile.skins) {
            if (s == null || s.url == null) {
                continue;
            }
            if ("ACTIVE".equals(s.state)) {
                picked = s;
                break;
            }
            if (picked == null) {
                picked = s;   // 服务端没标 ACTIVE 就回退第一个有效项
            }
        }
        if (picked == null || picked.variant == null) {
            return null;
        }
        if ("SLIM".equalsIgnoreCase(picked.variant)) {
            return Boolean.TRUE;
        }
        if ("CLASSIC".equalsIgnoreCase(picked.variant)) {
            return Boolean.FALSE;
        }
        return null;   // 未知取值 ⇒ 不猜
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    public static Optional<Map<TextureType, Texture>> getTextures(MinecraftProfileResponse profile) {
        Objects.requireNonNull(profile);

        Map<TextureType, Texture> textures = new EnumMap<>(TextureType.class);

        // ★★★★★ 2026-10-11【重大修复】必须取 **state == "ACTIVE"** 的那一项，
        //   不能取 `get(0)`！
        //
        //   真实原因（用户实测「切换披风主界面一直都是这个图案，从没变过」）：
        //   微软 profile 返回的数组**顺序 ≠ 激活项在第一位**。实测该账号返回：
        //       capes[0] = Menace   (state=INACTIVE)
        //       capes[1] = Home     (state=ACTIVE)   ← 真正在用的
        //       capes[2] = Purple Heart (state=INACTIVE)
        //       ...
        //   而这里原来写的是 `profile.capes.get(0)` ⇒ **永远取到列表第 0 件**，
        //   于是玩家无论怎么切披风，客户端拿到的永远是同一张
        //   ⇒「主界面披风从来没变过」。皮肤同理（skins[0] 未必是激活项）。
        //
        //   现在先找 ACTIVE；万一服务端没标（老接口/字段缺失）再回退到第 0 项。
        String skinUrl = null;
        if (profile.skins != null && !profile.skins.isEmpty()) {
            for (MinecraftProfileResponseSkin s : profile.skins) {
                if (s == null || s.url == null) {
                    continue;
                }
                if ("ACTIVE".equals(s.state)) {
                    skinUrl = s.url;
                    break;
                }
                if (skinUrl == null) {
                    skinUrl = s.url;   // 回退：先记住第一个有效的
                }
            }
        }
        if (skinUrl != null) {
            textures.put(TextureType.SKIN, new Texture(skinUrl, null));
        }

        // ★ 1.5.0 恢复：微软账号的披风此前被注释掉 ⇒ 从没拉下来过 ⇒ 人物背后永远没披风。
        //   （Account 里同时新增了 capeTexture 字段来存，见 Account.capeTexture。）
        String capeUrl = null;
        if (profile.capes != null && !profile.capes.isEmpty()) {
            for (MinecraftProfileResponseCape c : profile.capes) {
                if (c == null || c.url == null) {
                    continue;
                }
                if ("ACTIVE".equals(c.state)) {
                    capeUrl = c.url;
                    break;
                }
                if (capeUrl == null) {
                    capeUrl = c.url;   // 回退
                }
            }
        }
        if (capeUrl != null) {
            textures.put(TextureType.CAPE, new Texture(capeUrl, null));
        }

        return Optional.of(textures);
    }

    public static MinecraftProfileResponse getMinecraftProfile(String tokenType, String accessToken)
            throws IOException, AuthenticationException {
        HttpURLConnection conn = HttpRequest.GET("https://api.minecraftservices.com/minecraft/profile")
                .authorization(tokenType, accessToken)
                .createConnection();
        int responseCode = conn.getResponseCode();
        if (responseCode == HTTP_NOT_FOUND) {
            throw new NoMinecraftJavaEditionProfileException();
        } else if (responseCode != 200) {
            throw new ResponseCodeException(new URL("https://api.minecraftservices.com/minecraft/profile"), responseCode);
        }

        String result = NetworkUtils.readData(conn);
        return JsonUtils.fromNonNullJson(result, MinecraftProfileResponse.class);
    }

    public static class MinecraftProfileResponseSkin implements Validation {
        public String id;
        public String state;
        public String url;
        public String variant; // CLASSIC, SLIM
        public String alias;

        @Override
        public void validate() throws JsonParseException, TolerableValidationException {
            Validation.requireNonNull(id, "id cannot be null");
            Validation.requireNonNull(state, "state cannot be null");
            Validation.requireNonNull(url, "url cannot be null");
            Validation.requireNonNull(variant, "variant cannot be null");
        }
    }

    public static class MinecraftProfileResponseCape {
        // ★★★ 1.1.6：补全披风字段（照 FCL，供微软换皮对话框读取披风列表）
        public String id;
        public String state;
        public String url;
        public String alias;
    }

    public static class MinecraftProfileResponse extends MinecraftErrorResponse implements Validation {
        @SerializedName("id")
        public UUID id;
        @SerializedName("name")
        public String name;
        @SerializedName("skins")
        public List<MinecraftProfileResponseSkin> skins;
        @SerializedName("capes")
        public List<MinecraftProfileResponseCape> capes;

        @Override
        public void validate() throws JsonParseException, TolerableValidationException {
            Validation.requireNonNull(id, "id cannot be null");
            Validation.requireNonNull(name, "name cannot be null");
            Validation.requireNonNull(skins, "skins cannot be null");
            Validation.requireNonNull(capes, "capes cannot be null");
        }
    }

    private static class MinecraftErrorResponse {
        public String path;
        public String errorType;
        public String error;
        public String errorMessage;
        public String developerMessage;
    }

    public static class NoMinecraftJavaEditionProfileException extends AuthenticationException {
    }

    public static String ofJSONData(Map<Object, Object> data) {
        return new JSONObject(data).toString();
    }

    public static String ofFormData(Map<Object, Object> data) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Object, Object> entry : data.entrySet()) {
            if (builder.length() > 0) {
                builder.append("&");
            }
            try {
                builder.append(URLEncoder.encode(entry.getKey().toString(), "UTF-8"));
                builder.append("=");
                builder.append(URLEncoder.encode(entry.getValue().toString(), "UTF-8"));
            } catch (UnsupportedEncodingException e) {
                //Should not happen
            }
        }
        return builder.toString();
    }

    private static void throwResponseError(HttpURLConnection conn) throws IOException {
        String otherErrStr = "";
        String errStr = Tools.read(conn.getErrorStream());
        int code = conn.getResponseCode();
        Log.i("MicroAuth","Error code: " + code + ": " + conn.getResponseMessage() + "\n" + errStr);
        
        if (errStr.contains("NOT_FOUND") &&
            errStr.contains("The server has not found anything matching the request URI"))
        {
            // TODO localize this
            otherErrStr = "It seems that this Microsoft Account does not own the game. Make sure that you have bought/migrated to your Microsoft account.";
            throw new RuntimeException(otherErrStr);
        }

        // ★★★ 1.1.8：把原始技术错误（如 503 Service Unavailable）改成友好提示。
        //   微软服务/国内网络偶发 503/502/504，对用户展示「登录超时」而非原始错误流。
        String friendly;
        if (code == 503 || code == 502 || code == 504) {
            friendly = "登录超时：微软服务器繁忙或网络不稳定，请稍后重试。";
        } else if (code == 401 || code == 403) {
            friendly = "登录失败：请重新登录微软账号。";
        } else {
            friendly = "登录失败（错误码 " + code + "），请稍后重试。";
        }
        throw new RuntimeException(friendly);
    }
}

