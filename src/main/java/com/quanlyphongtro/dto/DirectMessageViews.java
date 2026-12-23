package com.quanlyphongtro.dto;

import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;

public final class DirectMessageViews {
  private DirectMessageViews() {}

  public record InboxItem(
      Long conversationId,
      Long roomId,
      String roomTitle,
      String otherPartyName,
      String latestMessage,
      Instant latestAt,
      long unreadCount,
      boolean readOnly) {}

  public record MessageRow(
      Long id, String senderName, boolean mine, String body, Instant createdAt) {}

  public record ThreadPage(
      Long conversationId,
      Long roomId,
      String roomTitle,
      String otherPartyName,
      boolean readOnly,
      boolean newestPage,
      long readThroughId,
      Page<MessageRow> messages) {}

  public record PollResponse(List<MessageRow> messages, long latestId) {}
}
