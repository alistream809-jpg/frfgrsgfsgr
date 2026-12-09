package com.mineai;

import net.minecraftforge.fml.loading.FMLPaths;
import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;

public final class Cfg {
    public static final String[] PROVIDERS = {"gemini", "openai", "claude"};
    public static final String[] NAMES = {"Gemini (Google)", "OpenAI (ChatGPT)", "Claude (Anthropic)"};
    public static final String[] MODELS = {"gemini-2.5-flash", "gpt-4o-mini", "claude-haiku-4-5"};
    private static final Properties P = new Properties();

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("mineai.properties"); }

    public static void load() {
        try (var in = Files.newInputStream(file())) { P.load(in); } catch (IOException ignored) { }
    }

    public static void save() {
        try (var out = Files.newOutputStream(file())) {
            P.store(out, "MineAI Assistant - API keys are stored in PLAIN TEXT. Never share this file.");
        } catch (IOException ignored) { }
    }

    public static int idx(String p) {
        for (int i = 0; i < PROVIDERS.length; i++) if (PROVIDERS[i].equals(p)) return i;
        return 0;
    }

    public static String provider() { return PROVIDERS[idx(P.getProperty("provider", "gemini"))]; }
    public static void provider(String p) { P.setProperty("provider", p); }
    public static String key(String p) { return P.getProperty("key." + p, ""); }
    public static String model(String p) {
        String m = P.getProperty("model." + p, "");
        return m.isBlank() ? MODELS[idx(p)] : m;
    }
    public static void set(String p, String model, String key) {
        P.setProperty("model." + p, model);
        P.setProperty("key." + p, key);
    }
    public static boolean context() { return Boolean.parseBoolean(P.getProperty("context", "false")); }
    public static void context(boolean b) { P.setProperty("context", String.valueOf(b)); save(); }
}
