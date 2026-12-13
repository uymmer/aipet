package com.gubhost.arachnepet;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 用户导入的 Live2D 模型存储：应用私有目录 files/user-models/<id>/，
 * registry.json 记录 [{id,name,entry}]。只存本地，不上传。
 */
public class ModelStore {

    private static File baseDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "user-models");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File registryFile(Context ctx) {
        return new File(baseDir(ctx), "registry.json");
    }

    private static JSONArray readRegistry(Context ctx) {
        try {
            File f = registryFile(ctx);
            if (!f.exists()) return new JSONArray();
            String text = new String(readAll(new FileInputStream(f)), StandardCharsets.UTF_8);
            return new JSONArray(text);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static void writeRegistry(Context ctx, JSONArray arr) throws IOException {
        try (FileOutputStream out = new FileOutputStream(registryFile(ctx))) {
            out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** 给 JS 的模型列表：[{id,name,url,builtin:false}] */
    public static String listJson(Context ctx) {
        JSONArray reg = readRegistry(ctx);
        JSONArray out = new JSONArray();
        for (int i = 0; i < reg.length(); i++) {
            JSONObject item = reg.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id");
            String entry = item.optString("entry");
            if (!new File(new File(baseDir(ctx), id), entry).exists()) continue;
            JSONObject o = new JSONObject();
            try {
                o.put("id", "user:" + id);
                o.put("name", item.optString("name", id));
                o.put("url", "user-models/" + id + "/" + entry);
                o.put("builtin", false);
            } catch (Exception ignored) {
            }
            out.put(o);
        }
        return out.toString();
    }

    public static boolean delete(Context ctx, String jsId) {
        String id = jsId != null && jsId.startsWith("user:") ? jsId.substring(5) : jsId;
        if (id == null || id.contains("/") || id.contains("..")) return false;
        try {
            JSONArray reg = readRegistry(ctx);
            JSONArray kept = new JSONArray();
            for (int i = 0; i < reg.length(); i++) {
                JSONObject item = reg.optJSONObject(i);
                if (item != null && !id.equals(item.optString("id"))) kept.put(item);
            }
            writeRegistry(ctx, kept);
            deleteRecursively(new File(baseDir(ctx), id));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 导入 zip：解压到临时目录，定位最浅的 .model3.json（优先非 -half），
     * 校验其引用的 moc3/贴图/物理/表情/动作文件齐全，缺文件明确报错。
     * 返回 JSON 字符串 {ok:true,id,name} 或 {error:"..."}。
     */
    public static String importZip(Context ctx, InputStream in, String displayName) {
        File tmp = new File(ctx.getCacheDir(), "import_tmp_" + System.currentTimeMillis());
        try {
            tmp.mkdirs();
            Set<String> files = unzip(in, tmp);
            String entry = findEntry(files);
            if (entry == null) {
                return error("包里没有找到 .model3.json，这不是完整的 Live2D 模型包");
            }
            List<String> missing = validate(tmp, entry, files);
            if (!missing.isEmpty()) {
                return error("模型缺文件：" + join(missing, "、") + "，请确认 zip 是完整模型包");
            }
            String name = displayName != null ? displayName.replaceAll("(?i)\\.zip$", "") : "";
            if (name.isEmpty()) name = new File(entry).getName().replace(".model3.json", "");
            String id = slug(name) + "_" + System.currentTimeMillis();
            File dest = new File(baseDir(ctx), id);
            if (!tmp.renameTo(dest)) {
                copyRecursively(tmp, dest);
                deleteRecursively(tmp);
            }
            JSONArray reg = readRegistry(ctx);
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("name", name);
            item.put("entry", entry);
            reg.put(item);
            writeRegistry(ctx, reg);
            JSONObject ok = new JSONObject();
            ok.put("ok", true);
            ok.put("id", "user:" + id);
            ok.put("name", name);
            return ok.toString();
        } catch (Exception e) {
            deleteRecursively(tmp);
            return error(e.getMessage() != null ? e.getMessage() : String.valueOf(e));
        }
    }

    private static String error(String msg) {
        try {
            return new JSONObject().put("error", msg).toString();
        } catch (Exception e) {
            return "{\"error\":\"导入失败\"}";
        }
    }

    private static Set<String> unzip(InputStream in, File destDir) throws IOException {
        Set<String> files = new HashSet<>();
        String destCanonical = destDir.getCanonicalPath();
        long total = 0;
        int count = 0;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            byte[] buf = new byte[65536];
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > 3000) throw new IOException("zip 内文件太多");
                String name = entry.getName().replace('\\', '/');
                if (name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")) continue;
                File out = new File(destDir, name);
                if (!out.getCanonicalPath().startsWith(destCanonical)) {
                    throw new IOException("zip 内含非法路径：" + name);
                }
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                if (out.getParentFile() != null) out.getParentFile().mkdirs();
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        total += n;
                        if (total > 300L * 1024 * 1024) throw new IOException("模型包太大（超过 300MB）");
                        fos.write(buf, 0, n);
                    }
                }
                files.add(name);
            }
        }
        if (files.isEmpty()) throw new IOException("zip 是空的或不是有效的 zip 文件");
        return files;
    }

    private static String findEntry(Set<String> files) {
        String best = null;
        for (String f : files) {
            if (!f.toLowerCase().endsWith(".model3.json")) continue;
            if (best == null || depth(f) < depth(best)
                    || (depth(f) == depth(best) && best.contains("-half") && !f.contains("-half"))) {
                best = f;
            }
        }
        return best;
    }

    private static int depth(String path) {
        int d = 0;
        for (int i = 0; i < path.length(); i++) if (path.charAt(i) == '/') d++;
        return d;
    }

    private static List<String> validate(File root, String entry, Set<String> files) throws Exception {
        List<String> missing = new ArrayList<>();
        String text = new String(readAll(new FileInputStream(new File(root, entry))),
                StandardCharsets.UTF_8);
        JSONObject json = new JSONObject(text);
        JSONObject fr = json.optJSONObject("FileReferences");
        if (fr == null) {
            missing.add("FileReferences");
            return missing;
        }
        String dir = entry.contains("/") ? entry.substring(0, entry.lastIndexOf('/') + 1) : "";
        List<String> refs = new ArrayList<>();
        addRef(refs, fr.optString("Moc", null));
        addRef(refs, fr.optString("Physics", null));
        addRef(refs, fr.optString("DisplayInfo", null));
        JSONArray textures = fr.optJSONArray("Textures");
        if (textures != null) for (int i = 0; i < textures.length(); i++) addRef(refs, textures.optString(i));
        JSONArray exprs = fr.optJSONArray("Expressions");
        if (exprs != null) for (int i = 0; i < exprs.length(); i++) {
            JSONObject e = exprs.optJSONObject(i);
            if (e != null) addRef(refs, e.optString("File", null));
        }
        JSONObject motions = fr.optJSONObject("Motions");
        if (motions != null) {
            Iterator<String> keys = motions.keys();
            while (keys.hasNext()) {
                JSONArray group = motions.optJSONArray(keys.next());
                if (group == null) continue;
                for (int i = 0; i < group.length(); i++) {
                    JSONObject m = group.optJSONObject(i);
                    if (m != null) addRef(refs, m.optString("File", null));
                }
            }
        }
        if (fr.optString("Moc", "").isEmpty()) missing.add("moc3 引用");
        for (String ref : refs) {
            String normalized = normalize(dir + ref);
            if (normalized == null || !files.contains(normalized)) missing.add(ref);
        }
        return missing;
    }

    private static void addRef(List<String> refs, String ref) {
        if (ref != null && !ref.isEmpty()) refs.add(ref);
    }

    private static String normalize(String path) {
        List<String> parts = new ArrayList<>();
        for (String part : path.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (parts.isEmpty()) return null;
                parts.remove(parts.size() - 1);
            } else {
                parts.add(part);
            }
        }
        return join(parts, "/");
    }

    private static String slug(String name) {
        String s = name.toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? "model" : s;
    }

    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = input.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static void copyRecursively(File src, File dest) throws IOException {
        if (src.isDirectory()) {
            dest.mkdirs();
            File[] children = src.listFiles();
            if (children != null) for (File c : children) copyRecursively(c, new File(dest, c.getName()));
        } else {
            if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
            try (InputStream in = new FileInputStream(src);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteRecursively(c);
        }
        f.delete();
    }
}
