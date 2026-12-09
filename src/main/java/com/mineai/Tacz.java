package com.mineai;

import com.google.gson.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Stream;
import java.util.zip.*;

/** Reads TACZ gun packs (zip/folder/mod jar) and builds validated gun item stacks. No TACZ classes are needed. */
public final class Tacz {
    public record Gun(String id, String type, double dmg, int ammo, int[] ext, String ammoId,
                      List<String> modes, Set<String> allowIds, Set<String> allowTypes) { }
    public record Att(String id, String type, int extLevel) { }
    public record Built(List<ItemStack> stacks, List<String> info, List<String> notes) { }
    public static final class Cat {
        public final Map<String, Gun> guns = new TreeMap<>();
        public final Map<String, Att> atts = new TreeMap<>();
    }

    private static final Pattern P_INDEX = Pattern.compile("^(?:.*/)?([^/]+)/index/(guns|attachments)/([^/]+)\\.json$");
    private static final Pattern P_DATA = Pattern.compile("^(?:.*/)?([^/]+)/data/(guns|attachments)/([^/]+)_data\\.json$");
    private static final Pattern P_TAG = Pattern.compile("^(?:.*/)?([^/]+)/tacz_tags/attachments/(.+)\\.json$");
    private static Cat cache;
    private static long cacheTime;

    public static boolean loaded() { return ModList.get().isLoaded("tacz"); }

    public static synchronized Cat get() {
        if (cache == null || System.currentTimeMillis() - cacheTime > 60000) {
            cache = build();
            cacheTime = System.currentTimeMillis();
        }
        return cache;
    }

    // ---------- scanning ----------
    private static boolean want(String n) {
        return n.endsWith(".json") && (P_INDEX.matcher(n).matches() || P_DATA.matcher(n).matches() || P_TAG.matcher(n).matches());
    }

    private static String read(Path f) {
        try { return Files.readString(f, StandardCharsets.UTF_8); } catch (IOException | RuntimeException e) { return null; }
    }

    private static void scan(Path r, Map<String, String> out) {
        try {
            String base = r.getFileName() + "/";
            if (Files.isDirectory(r)) {
                try (Stream<Path> w = Files.walk(r)) {
                    for (Path f : (Iterable<Path>) w::iterator) {
                        if (!Files.isRegularFile(f)) continue;
                        String n = r.relativize(f).toString().replace('\\', '/');
                        if (want(n)) { String s = read(f); if (s != null) out.put(base + n, s); }
                    }
                }
            } else {
                String name = r.toString().toLowerCase(Locale.ROOT);
                if (!name.endsWith(".zip") && !name.endsWith(".jar")) return;
                try (ZipFile z = new ZipFile(r.toFile())) {
                    Enumeration<? extends ZipEntry> en = z.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry e = en.nextElement();
                        if (e.isDirectory() || !want(e.getName())) continue;
                        try (InputStream in = z.getInputStream(e)) {
                            out.put(base + e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                        } catch (IOException ignored) { }
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    private static JsonObject obj(JsonElement e) { return e != null && e.isJsonObject() ? e.getAsJsonObject() : null; }
    private static String str(JsonObject o, String k, String d) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d;
    }
    private static int num(JsonObject o, String k, int d) {
        try { return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : d; } catch (RuntimeException e) { return d; }
    }

    private static void resolve(String key, Map<String, JsonElement> tags, Set<String> out, Set<String> seen) {
        if (!seen.add(key)) return;
        JsonElement e = tags.get(key);
        if (e == null) return;
        JsonArray arr = null;
        if (e.isJsonArray()) arr = e.getAsJsonArray();
        else if (e.isJsonObject() && e.getAsJsonObject().has("values") && e.getAsJsonObject().get("values").isJsonArray())
            arr = e.getAsJsonObject().getAsJsonArray("values");
        if (arr == null) return;
        for (JsonElement v : arr) {
            String s = null;
            if (v.isJsonPrimitive()) s = v.getAsString();
            else if (v.isJsonObject()) s = str(v.getAsJsonObject(), "id", null);
            if (s == null) continue;
            if (s.startsWith("#")) resolve(s.substring(1), tags, out, seen); else out.add(s);
        }
    }

    private static Cat build() {
        Map<String, String> files = new LinkedHashMap<>();
        List<Path> roots = new ArrayList<>();
        Path gd = FMLPaths.GAMEDIR.get();
        for (String d : new String[]{"tacz", "config/tacz/custom"}) {
            Path dir = gd.resolve(d);
            if (Files.isDirectory(dir)) {
                try (Stream<Path> s = Files.list(dir)) { s.forEach(roots::add); } catch (IOException ignored) { }
            }
        }
        try {
            var mf = ModList.get().getModFileById("tacz");
            if (mf != null) roots.add(mf.getFile().getFilePath());
        } catch (Throwable ignored) { }
        for (Path r : roots) scan(r, files);

        Map<String, JsonObject> idx = new HashMap<>(), data = new HashMap<>();
        Map<String, JsonElement> tags = new HashMap<>();
        for (var en : files.entrySet()) {
            String n = en.getKey();
            JsonElement j;
            try { j = JsonParser.parseString(en.getValue()); } catch (RuntimeException e) { continue; }
            Matcher m = P_INDEX.matcher(n);
            if (m.matches()) { JsonObject o = obj(j); if (o != null) idx.put(m.group(2) + "|" + m.group(1) + ":" + m.group(3), o); continue; }
            m = P_DATA.matcher(n);
            if (m.matches()) { JsonObject o = obj(j); if (o != null) data.put(m.group(2) + "|" + m.group(1) + ":" + m.group(3), o); continue; }
            m = P_TAG.matcher(n);
            if (m.matches()) tags.put(m.group(1) + ":" + m.group(2), j);
        }

        Cat c = new Cat();
        for (var en : idx.entrySet()) {
            String key = en.getKey();
            String kind = key.substring(0, key.indexOf('|'));
            String id = key.substring(key.indexOf('|') + 1);
            String ns = id.substring(0, id.indexOf(':')), name = id.substring(id.indexOf(':') + 1);
            JsonObject ij = en.getValue(), d = data.get(key);
            String type = str(ij, "type", "?").toLowerCase(Locale.ROOT);
            if (kind.equals("attachments")) {
                c.atts.put(id, new Att(id, type, num(d, "extended_mag_level", 0)));
                continue;
            }
            double dmg = 0;
            int ammo = 0;
            int[] ext = null;
            String ammoId = null;
            List<String> modes = new ArrayList<>();
            Set<String> allowTypes = null;
            if (d != null) {
                JsonObject b = obj(d.get("bullet"));
                try {
                    if (b != null && b.has("damage") && b.get("damage").isJsonPrimitive()) dmg = b.get("damage").getAsDouble();
                } catch (RuntimeException ignored) { }
                ammo = num(d, "ammo_amount", 0);
                if (d.has("extended_mag_ammo_amount") && d.get("extended_mag_ammo_amount").isJsonArray()) {
                    JsonArray a = d.getAsJsonArray("extended_mag_ammo_amount");
                    ext = new int[a.size()];
                    for (int i = 0; i < a.size(); i++) { try { ext[i] = a.get(i).getAsInt(); } catch (RuntimeException ignored) { } }
                }
                ammoId = str(d, "ammo", null);
                if (d.has("fire_mode") && d.get("fire_mode").isJsonArray())
                    for (JsonElement f : d.getAsJsonArray("fire_mode")) if (f.isJsonPrimitive()) modes.add(f.getAsString().toUpperCase(Locale.ROOT));
                if (d.has("allow_attachment_types") && d.get("allow_attachment_types").isJsonArray()) {
                    allowTypes = new HashSet<>();
                    for (JsonElement f : d.getAsJsonArray("allow_attachment_types")) if (f.isJsonPrimitive()) allowTypes.add(f.getAsString().toLowerCase(Locale.ROOT));
                }
            }
            Set<String> allowIds = new HashSet<>();
            resolve(ns + ":allow_attachments/" + name, tags, allowIds, new HashSet<>());
            c.guns.put(id, new Gun(id, type, dmg, ammo, ext, ammoId, modes, allowIds.isEmpty() ? null : allowIds, allowTypes));
        }
        return c;
    }

    // ---------- compatibility / catalog ----------
    public static boolean compatible(Gun g, Att a) {
        if (g.allowIds() != null) return g.allowIds().contains(a.id());
        if (g.allowTypes() != null) return g.allowTypes().contains(a.type());
        return true;
    }

    private static String detectType(String q) {
        String[][] m = {{"sniper", "sniper"}, {"keskin", "sniper"}, {"smg", "smg"}, {"pistol", "pistol"}, {"tabanca", "pistol"},
                {"shotgun", "shotgun"}, {"pompal", "shotgun"}, {"rpg", "rpg"}, {"roket", "rpg"}, {"lmg", "mg"},
                {"machine gun", "mg"}, {"makineli", "mg"}, {"rifle", "rifle"}, {"tüfek", "rifle"}, {"tufek", "rifle"}};
        for (String[] e : m) if (q.contains(e[0])) return e[1];
        return null;
    }

    public static String catalog(Cat c, String request) {
        String want = detectType(request.toLowerCase(Locale.ROOT));
        List<Gun> gs = new ArrayList<>();
        for (Gun g : c.guns.values()) if (want == null || g.type().equalsIgnoreCase(want)) gs.add(g);
        if (gs.isEmpty()) gs.addAll(c.guns.values());
        StringBuilder sb = new StringBuilder("TACZ guns (id,type,damage,magazine): ");
        for (Gun g : gs) sb.append(g.id()).append(',').append(g.type()).append(',')
                .append(g.dmg() == 0 ? "?" : String.valueOf(g.dmg())).append(',').append(g.ammo()).append("; ");
        Map<String, List<String>> by = new TreeMap<>();
        for (Att a : c.atts.values()) {
            boolean ok = false;
            for (Gun g : gs) if (compatible(g, a)) { ok = true; break; }
            if (ok) by.computeIfAbsent(a.type(), k -> new ArrayList<>()).add(a.id() + (a.extLevel() > 0 ? "(mag" + a.extLevel() + ")" : ""));
        }
        sb.append("\nAttachments by slot type (compatible with at least one listed gun):");
        for (var e : by.entrySet()) sb.append('\n').append(e.getKey()).append(": ").append(String.join(", ", e.getValue()));
        return sb.length() > 16000 ? sb.substring(0, 16000) : sb.toString();
    }

    // ---------- build ----------
    public static Built build(JsonObject spec, Cat c) {
        List<String> info = new ArrayList<>(), notes = new ArrayList<>();
        String gid = spec.get("gun").getAsString();
        Gun g = c.guns.get(gid);
        if (g == null) throw new IllegalArgumentException("unknown gun id " + gid);
        Item gunItem = BuiltInRegistries.ITEM.get(new ResourceLocation("tacz", "modern_kinetic_gun"));
        if (gunItem == Items.AIR) throw new IllegalArgumentException("TACZ gun item not found (is TACZ installed?)");
        String mode = spec.has("fire_mode") ? spec.get("fire_mode").getAsString().toUpperCase(Locale.ROOT) : "";
        if (g.modes().isEmpty() ? !List.of("SEMI", "AUTO", "BURST").contains(mode) : !g.modes().contains(mode))
            mode = g.modes().isEmpty() ? "SEMI" : g.modes().get(0);

        CompoundTag tag = new CompoundTag();
        tag.putString("GunId", gid);
        tag.putString("GunFireMode", mode);
        info.add("Gun: " + gid + " (" + g.type() + (g.dmg() > 0 ? ", dmg " + g.dmg() : "") + ")");
        info.add("Fire mode: " + mode);
        int ext = 0;
        Set<String> used = new HashSet<>();
        if (spec.has("attachments") && spec.get("attachments").isJsonObject()) {
            for (var en : spec.getAsJsonObject("attachments").entrySet()) {
                String slot = en.getKey().toLowerCase(Locale.ROOT);
                if (!en.getValue().isJsonPrimitive()) continue;
                String aid = en.getValue().getAsString();
                Att a = c.atts.get(aid);
                if (a == null) { notes.add("Dropped unknown attachment " + aid); continue; }
                if (!a.type().equals(slot)) { notes.add("Dropped " + aid + " (wrong slot '" + slot + "')"); continue; }
                if (!compatible(g, a)) { notes.add("Dropped " + aid + " (not compatible with " + gid + ")"); continue; }
                if (!used.add(slot)) continue;
                CompoundTag t2 = new CompoundTag();
                t2.putString("AttachmentId", aid);
                CompoundTag at = new CompoundTag();
                at.putString("id", "tacz:attachment");
                at.putByte("Count", (byte) 1);
                at.put("tag", t2);
                tag.put("Attachment" + slot.toUpperCase(Locale.ROOT), at);
                info.add(slot + ": " + aid);
                if (slot.equals("extended_mag")) ext = a.extLevel();
            }
        }
        int cap = g.ammo();
        if (ext > 0 && g.ext() != null && ext <= g.ext().length && g.ext()[ext - 1] > 0) cap = g.ext()[ext - 1];
        if (cap > 0) { tag.putInt("GunCurrentAmmoCount", cap); info.add("Magazine: " + cap); }
        tag.putBoolean("HasBulletInBarrel", true);
        ItemStack gun = new ItemStack(gunItem);
        gun.setTag(tag);
        List<ItemStack> out = new ArrayList<>();
        out.add(gun);

        int stacks = 2;
        try { if (spec.has("ammo_stacks")) stacks = Math.max(0, Math.min(4, spec.get("ammo_stacks").getAsInt())); } catch (RuntimeException ignored) { }
        if (g.ammoId() != null && stacks > 0) {
            Item am = BuiltInRegistries.ITEM.get(new ResourceLocation("tacz", "ammo"));
            if (am != Items.AIR) {
                for (int i = 0; i < stacks; i++) {
                    ItemStack s = new ItemStack(am);
                    s.setCount(s.getMaxStackSize());
                    CompoundTag t = new CompoundTag();
                    t.putString("AmmoId", g.ammoId());
                    s.setTag(t);
                    out.add(s);
                }
                info.add("Ammo: " + stacks + " stack(s) of " + g.ammoId());
            }
        }
        return new Built(out, info, notes);
    }
}
