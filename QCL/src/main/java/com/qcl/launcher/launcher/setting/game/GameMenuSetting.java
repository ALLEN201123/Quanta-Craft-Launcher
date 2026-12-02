package com.qcl.launcher.launcher.setting.game;

import com.google.gson.Gson;
import com.qcl.launcher.launcher.setting.game.child.MenuAppearanceSetting;
import com.qcl.launcher.launcher.setting.game.child.MenuFloatSetting;
import com.qcl.launcher.launcher.setting.game.child.MenuViewSetting;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.utils.file.FileStringUtils;
import java.io.File;

/* loaded from: classes2.dex */
public class GameMenuSetting {
    public static final int GAME_MENU_VERSION = 5;
    public boolean advanceInput;
    public boolean disableHalfScreen;
    public boolean enableSensor;
    public boolean enableTouch;
    public boolean hideLaunchLog;
    public boolean hideUI;
    /** ★ 1.6.6：游戏内悬浮菜单的外观（颜色/圆角/尺寸）。 */
    public MenuAppearanceSetting menuAppearance;
    public MenuFloatSetting menuFloatSetting;
    public boolean menuSlideSetting;
    public MenuViewSetting menuViewSetting;
    public int mouseMode;
    public boolean mousePatch;
    public int mouseSize;
    public float mouseSpeed;
    public int sensitivity;
    public int touchMode;
    public int version;

    public GameMenuSetting(MenuFloatSetting menuFloatSetting, MenuViewSetting menuViewSetting, boolean z, boolean z2, boolean z3, boolean z4, int i, boolean z5, boolean z6, int i2, int i3, float f, int i4, boolean z7, int i5) {
        this.menuAppearance = new MenuAppearanceSetting();
        this.menuFloatSetting = menuFloatSetting;
        this.menuViewSetting = menuViewSetting;
        this.menuSlideSetting = z;
        this.enableTouch = z2;
        this.mousePatch = z3;
        this.enableSensor = z4;
        this.sensitivity = i;
        this.advanceInput = z5;
        this.disableHalfScreen = z6;
        this.touchMode = i2;
        this.mouseMode = i3;
        this.mouseSpeed = f;
        this.mouseSize = i4;
        this.hideUI = z7;
        this.version = i5;
    }

    public static GameMenuSetting getGameMenuSetting() {
        String str = AppManifest.SETTING_DIR + "/game_menu_setting.json";
        if (!new File(str).exists()) {
            GameMenuSetting gameMenuSetting = new GameMenuSetting(new MenuFloatSetting(true, true, 0.5f, 0.5f), new MenuViewSetting(true, 0, 0.2f), true, true, false, false, 10, false, false, 0, 0, 1.0f, 16, false, GAME_MENU_VERSION);
            saveGameMenuSetting(gameMenuSetting);
            return gameMenuSetting;
        }
        GameMenuSetting gameMenuSetting2 = (GameMenuSetting) new Gson().fromJson(FileStringUtils.getStringFromFile(str), GameMenuSetting.class);
        if (gameMenuSetting2.version == 0) {
            gameMenuSetting2.enableTouch = true;
            gameMenuSetting2.mousePatch = false;
            gameMenuSetting2.enableSensor = false;
            gameMenuSetting2.sensitivity = 10;
            gameMenuSetting2.disableHalfScreen = false;
            gameMenuSetting2.touchMode = 0;
            gameMenuSetting2.mouseMode = 0;
            gameMenuSetting2.mouseSpeed = 1.0f;
            gameMenuSetting2.mouseSize = 16;
            gameMenuSetting2.hideUI = false;
            gameMenuSetting2.version = 4;
            saveGameMenuSetting(gameMenuSetting2);
        }
        if (gameMenuSetting2.version == 1) {
            gameMenuSetting2.sensitivity = 10;
            gameMenuSetting2.enableTouch = true;
            gameMenuSetting2.mousePatch = false;
            gameMenuSetting2.version = 4;
            saveGameMenuSetting(gameMenuSetting2);
        }
        if (gameMenuSetting2.version == 2) {
            gameMenuSetting2.enableTouch = true;
            gameMenuSetting2.mousePatch = false;
            gameMenuSetting2.version = 4;
            saveGameMenuSetting(gameMenuSetting2);
        }
        if (gameMenuSetting2.version != 3) {
            return ensureAppearance(gameMenuSetting2);
        }
        gameMenuSetting2.mousePatch = false;
        gameMenuSetting2.version = GAME_MENU_VERSION;
        saveGameMenuSetting(gameMenuSetting2);
        return ensureAppearance(gameMenuSetting2);
    }

    /**
     * ★ 1.6.6：保证 {@link #menuAppearance} 一定存在且数值合法。
     *
     * <p>旧版 json（version ≤ 4）里没有这个字段，Gson 反序列化后它是 null；
     * 直接拿去 onDraw 会 NPE。这里统一补上默认值并落盘，
     * 下次读到的就是带外观配置的新结构。
     */
    private static GameMenuSetting ensureAppearance(GameMenuSetting s) {
        if (s == null) {
            return s;
        }
        boolean dirty = false;
        if (s.menuAppearance == null) {
            s.menuAppearance = new MenuAppearanceSetting();
            dirty = true;
        } else {
            s.menuAppearance.sanitize();
        }
        if (s.version < GAME_MENU_VERSION) {
            s.version = GAME_MENU_VERSION;
            dirty = true;
        }
        if (dirty) {
            saveGameMenuSetting(s);
        }
        return s;
    }

    public static void saveGameMenuSetting(GameMenuSetting gameMenuSetting) {
        FileStringUtils.writeFile(AppManifest.SETTING_DIR + "/game_menu_setting.json", new Gson().toJson(gameMenuSetting));
    }
}
