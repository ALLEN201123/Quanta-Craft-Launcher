package com.qcl.launcher.utils.file;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Only the two same-name files are launcher metadata; everything else belongs to the player. */
public final class VersionFiles {
    private VersionFiles() {}

    public static boolean validName(String name) {
        if (name == null || name.trim().isEmpty() || !name.equals(name.trim())
                || ".".equals(name) || "..".equals(name) || name.endsWith(".")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c) || "/\\:*?\"<>|".indexOf(c) >= 0) return false;
        }
        return StandardCharsets.UTF_8.newEncoder().canEncode(name)
                && name.getBytes(StandardCharsets.UTF_8).length <= 250;
    }

    public static boolean selected(String root, String name, String current) {
        if (root == null || name == null || current == null) return false;
        return new File(new File(root, "versions"), name).equals(new File(current));
    }

    private static Path instance(String versions, String name) {
        if (versions == null || versions.isEmpty() || !validName(name)) return null;
        Path parent = new File(versions).toPath();
        if (!parent.isAbsolute() || !Files.isDirectory(parent, NOFOLLOW_LINKS)) return null;
        Path path = parent.resolve(name);
        if (!parent.equals(path.getParent()) || !Files.isDirectory(path, NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(path.resolve(name + ".jar"), NOFOLLOW_LINKS)
                || !Files.isRegularFile(path.resolve(name + ".json"), NOFOLLOW_LINKS)) return null;
        return path;
    }

    // Parse strictly, then replace just the root id literal. Preserve the exact text of
    // patches, inheritsFrom, unfamiliar keys, very large numbers and user formatting.
    static String updateId(String text, String from, String to) throws IOException {
        int field = 0;
        int id = 0;
        boolean replace = false;
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.beginObject();
            while (reader.hasNext()) {
                field++;
                if ("id".equals(reader.nextName())) {
                    if (id != 0 || reader.peek() != JsonToken.STRING) throw new IOException("Ambiguous id");
                    id = field;
                    replace = from.equals(reader.nextString());
                } else {
                    reader.skipValue();
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing JSON");
        }
        if (!replace) return text;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{' || c == '[') depth++;
            if (c == '}' || c == ']') depth--;
            if (c == '"') {
                i = endQuote(text, i);
            } else if (c == ':' && depth == 1 && --id == 0) {
                int start = text.indexOf('"', i + 1);
                if (start < 0) break;
                return text.substring(0, start) + new Gson().toJson(to)
                        + text.substring(endQuote(text, start) + 1);
            }
        }
        throw new IOException("No id literal");
    }

    private static int endQuote(String text, int start) throws IOException {
        for (int i = start + 1; i < text.length(); i++) {
            if (text.charAt(i) == '"') return i;
            if (text.charAt(i) == '\\') i++;
        }
        throw new IOException("Incomplete string");
    }

    interface Mover { void move(Path source, Path destination) throws IOException; }

    public static boolean rename(String versions, String from, String to) {
        return rename(versions, from, to, Files::move);
    }

    static synchronized boolean rename(String versions, String from, String to, Mover mover) {
        Path jar = null, json = null, nextJar = null, nextJson = null, stage = null;
        boolean jarMoved = false, jsonMoved = false;
        try {
            Path src = instance(versions, from);
            if (src == null || !validName(to) || from.equals(to)) return false;
            Path dst = src.resolveSibling(to);
            jar = src.resolve(from + ".jar");
            json = src.resolve(from + ".json");
            nextJar = src.resolve(to + ".jar");
            nextJson = src.resolve(to + ".json");
            if (!Files.notExists(dst, NOFOLLOW_LINKS) || !Files.notExists(nextJar, NOFOLLOW_LINKS)
                    || !Files.notExists(nextJson, NOFOLLOW_LINKS) || Files.size(json) > 32L * 1024 * 1024) {
                return false;
            }
            String original = StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(Files.readAllBytes(json))).toString();
            String updated = updateId(original, from, to);
            if (!updated.equals(original)) {
                stage = Files.createTempFile(src, ".qcl-", ".tmp");
                Files.write(stage, updated.getBytes(StandardCharsets.UTF_8));
            }
            // Same filesystem, no REPLACE_EXISTING. The directory move is the commit.
            mover.move(jar, nextJar);
            jarMoved = true;
            mover.move(stage == null ? json : stage, nextJson);
            jsonMoved = true;
            mover.move(src, dst);
            if (stage != null) {
                // The old JSON is redundant only after commit. If unavailable, keep it as a backup.
                try { Files.delete(dst.resolve(json.getFileName())); }
                catch (IOException | SecurityException ignored) {}
            }
            return true;
        } catch (IOException | RuntimeException failure) {
            // Restore the exact original, not a second serialisation. Never overwrite a collision.
            if (jsonMoved) {
                try {
                    if (stage == null) Files.move(nextJson, json);
                    else Files.delete(nextJson);
                } catch (IOException | RuntimeException ignored) {}
            }
            if (jarMoved) {
                try { Files.move(nextJar, jar); }
                catch (IOException | RuntimeException ignored) {}
            }
            if (stage != null && !jsonMoved) {
                try { Files.deleteIfExists(stage); }
                catch (IOException | RuntimeException ignored) {}
            }
            return false;
        }
    }

    /** Called only after the existing delete confirmation. Never follow links to shared saves. */
    public static synchronized boolean deleteConfirmed(String versions, String name) {
        try {
            Path src = instance(versions, name);
            if (src == null) return false;
            Files.walkFileTree(src, new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                    if (error != null) throw error;
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
            return Files.notExists(src, NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
}
