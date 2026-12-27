package com.qcl.launcher.launcher.download.modloader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.qcl.launcher.utils.file.VersionFiles;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static com.qcl.launcher.launcher.download.modloader.ModLoaderDetector.*;

/** Extracts evidence from actual launch keys instead of scoring arbitrary text. */
final class LoaderMetadata {
    private static final long MAX_JSON_BYTES = 8L * 1024 * 1024;
    private LoaderMetadata() {}

    static String detect(File dir) {
        File versions = dir == null ? null : dir.getParentFile();
        if (versions == null || !dir.isDirectory()) return null;
        Set<String> seen = new HashSet<>();
        for (int depth = 0; dir != null && depth < 8; depth++) {
            String name = dir.getName();
            if (!VersionFiles.validName(name) || !seen.add(name)) return null;
            File file = new File(dir, name + ".json");
            if (!file.isFile() || file.length() > MAX_JSON_BYTES) return null;
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                JsonElement parsed = JsonParser.parseReader(reader);
                if (!parsed.isJsonObject()) return null;
                JsonObject version = parsed.getAsJsonObject();
                String loader = fromVersion(version);
                if (loader != null) return loader;
                String parent = string(version.get("inheritsFrom"));
                dir = VersionFiles.validName(parent) ? new File(versions, parent) : null;
            } catch (IOException | RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String fromVersion(JsonObject v) {
        String direct = entrypoint(v);
        if (direct != null) return direct;
        JsonArray patches = array(v.get("patches"));
        String patchId = null;
        if (patches != null) {
            for (JsonElement p : patches) {
                if (!p.isJsonObject()) continue;
                JsonObject patch = p.getAsJsonObject();
                String entry = entrypoint(patch);
                if (entry != null) return entry;
                String id = string(patch.get("id"));
                if (isLoader(id)) patchId = choose(patchId, id);
            }
        }
        if (patchId != null) return patchId;
        String library = fromLibraries(v);
        if (patches != null) {
            for (JsonElement p : patches) {
                if (p.isJsonObject()) library = choose(library, fromLibraries(p.getAsJsonObject()));
            }
        }
        return library;
    }

    private static String entrypoint(JsonObject o) {
        String main = string(o.get("mainClass")).toLowerCase(Locale.ROOT);
        if (main.startsWith("net.fabricmc.loader.")) return FABRIC;
        if (main.startsWith("org.quiltmc.loader.")) return QUILT;
        if (main.startsWith("net.neoforged.")) return NEOFORGE;
        if (main.startsWith("net.minecraftforge.") || main.startsWith("cpw.mods.fml.")) return FORGE;
        if (main.startsWith("com.mumfrey.liteloader.")) return LITELOADER;
        String loader = target(string(o.get("minecraftArguments")));
        JsonElement arguments = o.get("arguments");
        if (arguments != null && arguments.isJsonObject()) {
            JsonArray game = array(arguments.getAsJsonObject().get("game"));
            if (game != null) {
                boolean next = false;
                for (JsonElement value : game) {
                    String arg = string(value);
                    if (arg.startsWith("--launchTarget=")) loader = choose(loader, targetName(arg.substring(15)));
                    if (next) loader = choose(loader, targetName(arg));
                    next = "--launchTarget".equals(arg);
                }
            }
        }
        return loader;
    }

    private static String target(String args) {
        String[] parts = args.trim().split("\\s+");
        for (int i = 1; i < parts.length; i++) {
            if ("--launchTarget".equals(parts[i - 1])) return targetName(parts[i]);
        }
        return null;
    }

    private static String targetName(String arg) {
        String s = arg.toLowerCase(Locale.ROOT);
        if (s.startsWith("neoforge")) return NEOFORGE;
        if (s.startsWith("forge") || "fmlclient".equals(s) || "fmlserver".equals(s)) return FORGE;
        return null;
    }

    private static String fromLibraries(JsonObject v) {
        String loader = null;
        JsonArray libs = array(v.get("libraries"));
        if (libs != null) {
            for (JsonElement lib : libs) {
                if (!lib.isJsonObject()) continue;
                String[] name = string(lib.getAsJsonObject().get("name")).toLowerCase(Locale.ROOT).split(":", 3);
                if (name.length < 3) continue;
                String g = name[0], a = name[1];
                if ("net.neoforged".equals(g) && ("neoforge".equals(a) || "forge".equals(a)
                        || "loader".equals(a) || "fmlloader".equals(a))) loader = choose(loader, NEOFORGE);
                if ("net.minecraftforge".equals(g) && ("forge".equals(a) || "fmlloader".equals(a)
                        || "fml".equals(a) || "fmlcore".equals(a))) loader = choose(loader, FORGE);
                if ("org.quiltmc".equals(g) && "quilt-loader".equals(a)) loader = choose(loader, QUILT);
                if ("net.fabricmc".equals(g) && "fabric-loader".equals(a)) loader = choose(loader, FABRIC);
                if ("com.mumfrey".equals(g) && "liteloader".equals(a)) loader = choose(loader, LITELOADER);
            }
        }
        return loader;
    }

    private static boolean isLoader(String id) {
        return priority(id) > 0;
    }

    private static String choose(String left, String right) {
        return priority(left) >= priority(right) ? left : right;
    }

    private static int priority(String id) {
        if (NEOFORGE.equals(id)) return 5;
        if (FORGE.equals(id)) return 4;
        if (QUILT.equals(id)) return 3;
        if (LITELOADER.equals(id)) return 2;
        if (FABRIC.equals(id)) return 1;
        return 0;
    }

    private static JsonArray array(JsonElement value) {
        return value == null || !value.isJsonArray() ? null : value.getAsJsonArray();
    }

    private static String string(JsonElement value) {
        return value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                ? "" : value.getAsString();
    }
}
