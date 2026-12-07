package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "direct_messages",
    indexes = {
      @Index(name = "ix_direct_message_conversation_id", columnList = "conversation_id,id"),
      @Index(
          name = "ix_direct_message_conversation_sender_id",
          columnList = "conversation_id,sender_id,id")
    })
public class DirectMessage extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "conversation_id", nullable = false)
  private DirectConversation conversation;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sender_id", nullable = false)
  private Account sender;

  @Column(name = "body", nullable = false, length = 2000)
  private String body;
}
