package com.zoltraak.ai;

import android.graphics.Color;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * WhatsApp-style Group Chat RecyclerView adapter.
 * Displays circular custom avatars, colored sender names, right-aligned
 * "AI 1" / "AI 2" badge tags, quoted reply blocks, and timestamps.
 */
public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.MessageViewHolder> {

    public interface OnMessageActionListener {
        void onQuoteMessage(ChatMessage msg);
        void onSpeakMessage(ChatMessage msg);
    }

    private final List<ChatMessage> items = new ArrayList<>();
    private final SaveManager saveManager;
    private final OnMessageActionListener listener;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("hh:mm a", Locale.US);

    public ChatAdapter(SaveManager saveManager, OnMessageActionListener listener) {
        this.saveManager = saveManager;
        this.listener = listener;
    }

    public void submitList(List<ChatMessage> newMessages) {
        items.clear();
        if (newMessages != null) {
            items.addAll(newMessages);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public MessageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_chat_message, parent, false);
        return new MessageViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull MessageViewHolder holder, int position) {
        ChatMessage msg = items.get(position);
        boolean isUser = ChatMessage.SENDER_USER.equals(msg.senderId);
        boolean isAi1 = ChatMessage.SENDER_AI_1.equals(msg.senderId);

        LinearLayout.LayoutParams cardParams =
                (LinearLayout.LayoutParams) holder.bubbleCard.getLayoutParams();

        if (isUser) {
            holder.avatarView.setVisibility(View.GONE);
            holder.headerRow.setVisibility(View.GONE);
            holder.bubbleCard.setBackgroundResource(R.drawable.bg_bubble_outgoing);
            cardParams.gravity = Gravity.END;
            cardParams.setMarginStart(72);
            cardParams.setMarginEnd(8);
        } else {
            holder.avatarView.setVisibility(View.VISIBLE);
            holder.headerRow.setVisibility(View.VISIBLE);
            holder.bubbleCard.setBackgroundResource(R.drawable.bg_bubble_incoming);
            cardParams.gravity = Gravity.START;
            cardParams.setMarginStart(6);
            cardParams.setMarginEnd(64);

            int accentColor = isAi1 ? Color.parseColor("#FF7043") : Color.parseColor("#53BDEB");
            holder.senderNameText.setText(msg.senderName);
            holder.senderNameText.setTextColor(accentColor);

            if (!msg.aiTag.isEmpty()) {
                holder.aiTagBadge.setVisibility(View.VISIBLE);
                holder.aiTagBadge.setText(msg.aiTag);
                holder.aiTagBadge.setTextColor(accentColor);
            } else {
                holder.aiTagBadge.setVisibility(View.GONE);
            }

            AvatarHelper.bindAvatar(
                    holder.avatarView,
                    saveManager.getAvatarFile(isAi1),
                    msg.senderName,
                    accentColor
            );
        }
        holder.bubbleCard.setLayoutParams(cardParams);

        if (msg.hasQuote()) {
            holder.quoteBox.setVisibility(View.VISIBLE);
            holder.quoteSenderText.setText(msg.replyToSender);
            holder.quoteBodyText.setText(msg.replyToText);
            int stripeColor = msg.replyToSender.toLowerCase(Locale.US).contains("frieren")
                    ? Color.parseColor("#53BDEB")
                    : Color.parseColor("#FF7043");
            holder.quoteStripe.setBackgroundColor(stripeColor);
            holder.quoteSenderText.setTextColor(stripeColor);
        } else {
            holder.quoteBox.setVisibility(View.GONE);
        }

        holder.messageBodyText.setText(msg.text);
        holder.timestampText.setText(timeFormat.format(new Date(msg.timestampMs)));

        holder.bubbleCard.setOnClickListener(v -> {
            if (listener != null && !isUser) {
                listener.onSpeakMessage(msg);
            }
        });
        holder.bubbleCard.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onQuoteMessage(msg);
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class MessageViewHolder extends RecyclerView.ViewHolder {
        final ImageView avatarView;
        final LinearLayout bubbleCard;
        final LinearLayout headerRow;
        final TextView senderNameText;
        final TextView aiTagBadge;
        final LinearLayout quoteBox;
        final View quoteStripe;
        final TextView quoteSenderText;
        final TextView quoteBodyText;
        final TextView messageBodyText;
        final TextView timestampText;

        MessageViewHolder(@NonNull View itemView) {
            super(itemView);
            avatarView = itemView.findViewById(R.id.imgAvatar);
            bubbleCard = itemView.findViewById(R.id.bubbleCard);
            headerRow = itemView.findViewById(R.id.headerRow);
            senderNameText = itemView.findViewById(R.id.txtSenderName);
            aiTagBadge = itemView.findViewById(R.id.txtAiTag);
            quoteBox = itemView.findViewById(R.id.quoteBox);
            quoteStripe = itemView.findViewById(R.id.quoteStripe);
            quoteSenderText = itemView.findViewById(R.id.txtQuoteSender);
            quoteBodyText = itemView.findViewById(R.id.txtQuoteBody);
            messageBodyText = itemView.findViewById(R.id.txtMessageBody);
            timestampText = itemView.findViewById(R.id.txtTimestamp);
        }
    }
}
