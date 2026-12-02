package com.qcl.launcher.launcher.server;

/**
 * 一个下载来源：**人类可读的标签 + 直链 URL**。
 *
 * <p>为什么单独抽一个类：多源回退时失败原因要能落成「哪个源、为什么失败」给人看。
 * 只存 URL 的话界面只能显示一长串地址，用户不知道那是官方还是镜像；
 * 带上 label（如「BMCLAPI 镜像」「Mojang 官方」）后，报错可以直接说
 * 「Mojang 官方：连接超时；BMCLAPI 镜像：校验失败」。
 *
 * <p>不可变对象：多源下载会在多个线程里被读，不可变最省心。
 */
public final class DownloadSource {

    /** 显示用名称，例如「Mojang 官方」 */
    private final String label;
    /** 直链地址 */
    private final String url;

    public DownloadSource(String label, String url) {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("下载地址不能为空");
        }
        this.label = (label == null || label.trim().isEmpty()) ? url : label;
        this.url = url.trim();
    }

    /** 简写工厂，少敲一层 new */
    public static DownloadSource of(String label, String url) {
        return new DownloadSource(label, url);
    }

    public String getLabel() {
        return label;
    }

    public String getUrl() {
        return url;
    }

    @Override
    public String toString() {
        return label + " <" + url + ">";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DownloadSource)) {
            return false;
        }
        DownloadSource other = (DownloadSource) o;
        return url.equals(other.url);
    }

    @Override
    public int hashCode() {
        return url.hashCode();
    }
}
