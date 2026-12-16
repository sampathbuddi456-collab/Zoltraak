package com.zoltraak.ai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Sentence-Stitching Grammar Engine that loads assets/seed/lexicon.json
 * and composes distinct persona-styled responses from retrieved HDC vectors.
 */
public class GrammarEngine {

    private final List<String> nouns = new ArrayList<>();
    private final List<String> verbs = new ArrayList<>();
    private final List<String> adjectives = new ArrayList<>();
    private final List<String> ai1Openers = new ArrayList<>();
    private final List<String> ai2Openers = new ArrayList<>();
    private final List<String> connectors = new ArrayList<>();
    private final Random rng = new Random();

    public void loadFromAssets(Context context) {
        try (InputStream in = context.getAssets().open("seed/lexicon.json");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            JSONObject root = new JSONObject(out.toString(StandardCharsets.UTF_8.name()));
            readArray(root, "nouns", nouns);
            readArray(root, "verbs", verbs);
            readArray(root, "adjectives", adjectives);
            readArray(root, "ai1_openers", ai1Openers);
            readArray(root, "ai2_openers", ai2Openers);
            readArray(root, "connectors", connectors);
        } catch (Exception ignored) {
            seedFallback();
        }
        if (ai1Openers.isEmpty() || ai2Openers.isEmpty()) {
            seedFallback();
        }
    }

    public String composeAiOneReply(String userName, String prompt, List<String> recalledFacts, float arousal) {
        String opener = pick(ai1Openers, "I have reviewed that carefully.");
        String core = cleanFragment(recalledFacts.isEmpty() ? "" : recalledFacts.get(0));
        String second = recalledFacts.size() > 1 ? cleanFragment(recalledFacts.get(1)) : "";
        String link = pick(connectors, "Furthermore,");

        StringBuilder sb = new StringBuilder();
        if (prompt != null && prompt.toLowerCase().contains("remember")) {
            sb.append("Understood, ").append(userName)
              .append(". I have anchored this into permanent memory so it will not fade overnight.");
            return sb.toString();
        }

        sb.append(opener).append(" ");
        if (!core.isEmpty()) {
            sb.append(core);
            if (!core.endsWith(".")) sb.append(".");
            if (!second.isEmpty()) {
                sb.append(" ").append(link).append(" ").append(lowerFirst(second));
                if (!second.endsWith(".")) sb.append(".");
            }
        } else {
            String noun = pick(nouns, "details");
            String verb = pick(verbs, "verify");
            sb.append(userName).append(", I will ").append(verb)
              .append(" the relevant ").append(noun)
              .append(" and keep our notes orderly.");
        }

        if (arousal > 0.72f) {
            sb.append(" Please let me know if you need a structured follow-up.");
        }
        return sb.toString().trim();
    }

    public String composeAiTwoReply(String userName, String prompt, List<String> recalledFacts, float curiosity) {
        String opener = pick(ai2Openers, "Hm. That reminds me of something from a long time ago.");
        String core = cleanFragment(recalledFacts.isEmpty() ? "" : recalledFacts.get(0));
        String deepLink = recalledFacts.size() > 1 ? cleanFragment(recalledFacts.get(1)) : "";

        StringBuilder sb = new StringBuilder();
        if (prompt != null && prompt.toLowerCase().contains("remember")) {
            sb.append("Alright, ").append(userName)
              .append(". I set a priority anchor on that—even a hundred years of dreaming will not clear it.");
            return sb.toString();
        }

        sb.append(opener).append(" ");
        if (!core.isEmpty()) {
            sb.append(core);
            if (!core.endsWith(".")) sb.append(".");
            if (!deepLink.isEmpty()) {
                sb.append(" When you trace it further, ").append(lowerFirst(deepLink));
                if (!deepLink.endsWith(".")) sb.append(".");
            }
        } else {
            String adj = pick(adjectives, "peculiar");
            String noun = pick(nouns, "pattern");
            sb.append("It is a ").append(adj).append(" ").append(noun)
              .append(", ").append(userName)
              .append(". I will keep pondering it while wandering through archives.");
        }

        if (curiosity > 0.70f) {
            sb.append(" There is probably another layer hidden beneath it.");
        }
        return sb.toString().trim();
    }

    public String composeBackchannelTopic(boolean isAiOne) {
        String noun = pick(nouns, "archive");
        String adj = pick(adjectives, "subtle");
        String verb = pick(verbs, "trace");
        if (isAiOne) {
            return "I organized our recent notes on the " + adj + " " + noun + ". Did you finish verifying your half?";
        }
        return "I was just trying to " + verb + " a " + adj + " " + noun + " from the archive. No rush, though.";
    }

    private static String cleanFragment(String raw) {
        if (raw == null) return "";
        return raw.replaceFirst("^\\[[^\\]]+\\]\\s*", "")
                  .replaceFirst("^AI [12] [^:]+:\\s*", "")
                  .trim();
    }

    private static String lowerFirst(String s) {
        if (s.isEmpty()) return s;
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private String pick(List<String> list, String fallback) {
        if (list == null || list.isEmpty()) return fallback;
        return list.get(rng.nextInt(list.size()));
    }

    private static void readArray(JSONObject root, String key, List<String> target) {
        JSONArray arr = root.optJSONArray(key);
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            String v = arr.optString(i, "").trim();
            if (!v.isEmpty()) target.add(v);
        }
    }

    private void seedFallback() {
        ai1Openers.add("I have reviewed that carefully.");
        ai2Openers.add("Hm. That reminds me of something from a long time ago.");
        connectors.add("Furthermore,");
        nouns.add("grimoire");
        verbs.add("verify");
        adjectives.add("quiet");
    }
          }
