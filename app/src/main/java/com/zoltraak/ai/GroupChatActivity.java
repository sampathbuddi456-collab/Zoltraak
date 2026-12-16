package com.zoltraak.ai;

import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * WhatsApp-style private Group Chat with AI 1 (Fern) and AI 2 (Frieren).
 * Supports long-press quoted replies, tap-to-speak voice playback,
 * and automatic TTS toggle.
 */
public class GroupChatActivity extends AppCompatActivity implements BrainEngine.Listener {

    private SaveManager saveManager;
    private BrainEngine brainEngine;
    private ChatAdapter chatAdapter;

    private RecyclerView rvGroupChat;
    private EditText edtGroupInput;
    private LinearLayout replyPreviewBar;
    private TextView txtReplyPreviewSender;
    private TextView txtReplyPreviewBody;
    private TextView txtGroupTitle;
    private TextView txtGroupSubtitle;
    private ImageView imgGroupAi1;
    private ImageView imgGroupAi2;
    private ImageButton btnToggleVoice;

    private ChatMessage quotedMessage = null;
    private boolean autoSpeak = false;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService chatWorker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_group_chat);

        saveManager = new SaveManager(this);
        brainEngine = BrainEngine.getInstance(this);

        rvGroupChat = findViewById(R.id.rvGroupChat);
        edtGroupInput = findViewById(R.id.edtGroupInput);
        replyPreviewBar = findViewById(R.id.replyPreviewBar);
        txtReplyPreviewSender = findViewById(R.id.txtReplyPreviewSender);
        txtReplyPreviewBody = findViewById(R.id.txtReplyPreviewBody);
        txtGroupTitle = findViewById(R.id.txtGroupTitle);
        txtGroupSubtitle = findViewById(R.id.txtGroupSubtitle);
        imgGroupAi1 = findViewById(R.id.imgGroupAi1);
        imgGroupAi2 = findViewById(R.id.imgGroupAi2);
        btnToggleVoice = findViewById(R.id.btnToggleVoice);

        ImageButton btnBack = findViewById(R.id.btnBack);
        ImageButton btnCancelReply = findViewById(R.id.btnCancelReply);
        ImageButton btnSendGroup = findViewById(R.id.btnSendGroup);

        chatAdapter = new ChatAdapter(saveManager, new ChatAdapter.OnMessageActionListener() {
            @Override
            public void onQuoteMessage(ChatMessage msg) {
                setQuotedMessage(msg);
            }

            @Override
            public void onSpeakMessage(ChatMessage msg) {
                brainEngine.getVoiceController().speak(msg.senderId, msg.text);
            }
        });

        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rvGroupChat.setLayoutManager(lm);
        rvGroupChat.setAdapter(chatAdapter);

        btnBack.setOnClickListener(v -> finish());
        btnCancelReply.setOnClickListener(v -> clearQuotedMessage());
        btnToggleVoice.setOnClickListener(v -> toggleAutoSpeak());
        btnSendGroup.setOnClickListener(v -> sendCurrentMessage());

        bindHeader();
        updateVoiceIcon();
    }

    @Override
    protected void onResume() {
        super.onResume();
        brainEngine.addListener(this);
        onMessagesUpdated();
    }

    @Override
    protected void onPause() {
        brainEngine.removeListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        chatWorker.shutdown();
        super.onDestroy();
    }

    private void bindHeader() {
        JSONObject cfg = saveManager.loadConfig();
        String userName = cfg.optString("userName", "Traveler");
        String ai1Name = cfg.optString("ai1Name", "Fern");
        String ai2Name = cfg.optString("ai2Name", "Frieren");

        txtGroupTitle.setText(ai1Name + " & " + ai2Name);
        txtGroupSubtitle.setText("You (" + userName + "), " + ai1Name + " [AI 1], " + ai2Name + " [AI 2]");

        AvatarHelper.bindAvatar(imgGroupAi1, saveManager.getAvatarFile(true), ai1Name, Color.parseColor("#FF7043"));
        AvatarHelper.bindAvatar(imgGroupAi2, saveManager.getAvatarFile(false), ai2Name, Color.parseColor("#53BDEB"));
    }

    private void sendCurrentMessage() {
        String raw = edtGroupInput.getText().toString().trim();
        if (raw.isEmpty()) return;

        ChatMessage quoteSnapshot = quotedMessage;
        edtGroupInput.setText("");
        clearQuotedMessage();

        chatWorker.execute(() -> brainEngine.handleUserGroupMessage(raw, quoteSnapshot, autoSpeak));
    }

    private void setQuotedMessage(ChatMessage msg) {
        quotedMessage = msg;
        replyPreviewBar.setVisibility(View.VISIBLE);
        txtReplyPreviewSender.setText("Replying to " + msg.senderName);
        txtReplyPreviewBody.setText(msg.text);
    }

    private void clearQuotedMessage() {
        quotedMessage = null;
        replyPreviewBar.setVisibility(View.GONE);
    }

    private void toggleAutoSpeak() {
        autoSpeak = !autoSpeak;
        if (!autoSpeak) {
            brainEngine.getVoiceController().stop();
        }
        updateVoiceIcon();
    }

    private void updateVoiceIcon() {
        btnToggleVoice.setAlpha(autoSpeak ? 1.0f : 0.45f);
    }

    @Override
    public void onMessagesUpdated() {
        uiHandler.post(() -> {
            chatAdapter.submitList(brainEngine.getGroupMessages());
            int count = chatAdapter.getItemCount();
            if (count > 0) {
                rvGroupChat.scrollToPosition(count - 1);
            }
        });
    }

    @Override
    public void onStateChanged(boolean isDreaming, String statusText) {
        // Group chat remains accessible even during Dreaming hours
    }
}
