package com.zoltraak.ai;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * Chat message model supporting WhatsApp-style group chat metadata:
 * sender name, right-aligned "AI 1" / "AI 2" badge tag, quoted replies,
 * and channel separation (Group Chat vs. Private Backchannel).
 */
public class ChatMessage {

    public static final String SENDER_USER = "USER";
    public static final String SENDER_AI_1 = "AI_1";
    public static final String SENDER_AI_2 = "AI_2";
    public static final String SENDER_SYSTEM = "SYSTEM";

    public final String id;
    public final String senderId;
    public final String senderName;
    public final String aiTag;
    public final String text;
    public final long timestampMs;
    public final String replyToSender;
    public final String replyToText;
    public final boolean isBackchannel;

    public ChatMessage(
            String id,
            String senderId,
            String senderName,
            String aiTag,
            String text,
            long timestampMs,
            String replyToSender,
            String replyToText,
            boolean isBackchannel) {
        this.id = (id == null || id.isEmpty()) ? UUID.randomUUID().toString() : id;
        this.senderId = senderId;
        this.senderName = senderName;
        this.aiTag = aiTag == null ? "" : aiTag;
        this.text = text == null ? "" : text;
        this.timestampMs = timestampMs;
        this.replyToSender = replyToSender == null ? "" : replyToSender;
        this.replyToText = replyToText == null ? "" : replyToText;
        this.isBackchannel = isBackchannel;
    }

    public static ChatMessage create(
            String senderId,
            String senderName,
            String text,
            boolean isBackchannel) {
        String tag = "";
        if (SENDER_AI_1.equals(senderId)) tag = "AI 1";
        else if (SENDER_AI_2.equals(senderId)) tag = "AI 2";
        return new ChatMessage(
                UUID.randomUUID().toString(),
                senderId,
                senderName,
                tag,
                text,
                System.currentTimeMillis(),
                "",
                "",
                isBackchannel
        );
    }

    public static ChatMessage createReply(
            String senderId,
            String senderName,
            String text,
            ChatMessage quoted,
            boolean isBackchannel) {
        String tag = "";
        if (SENDER_AI_1.equals(senderId)) tag = "AI 1";
        else if (SENDER_AI_2.equals(senderId)) tag = "AI 2";
        String qSender = quoted != null ? quoted.senderName : "";
        String qText = quoted != null ? quoted.text : "";
        return new ChatMessage(
                UUID.randomUUID().toString(),
                senderId,
                senderName,
                tag,
                text,
                System.currentTimeMillis(),
                qSender,
                qText,
                isBackchannel
        );
    }

    public boolean hasQuote() {
        return !replyToText.isEmpty();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("senderId", senderId);
        obj.put("senderName", senderName);
        obj.put("aiTag", aiTag);
        obj.put("text", text);
        obj.put("timestampMs", timestampMs);
        obj.put("replyToSender", replyToSender);
        obj.put("replyToText", replyToText);
        obj.put("isBackchannel", isBackchannel);
        return obj;
    }

    public static ChatMessage fromJson(JSONObject obj) {
        return new ChatMessage(
                obj.optString("id", UUID.randomUUID().toString()),
                obj.optString("senderId", SENDER_SYSTEM),
                obj.optString("senderName", "System"),
                obj.optString("aiTag", ""),
                obj.optString("text", ""),
                obj.optLong("timestampMs", System.currentTimeMillis()),
                obj.optString("replyToSender", ""),
                obj.optString("replyToText", ""),
                obj.optBoolean("isBackchannel", false)
        );
    }
}
