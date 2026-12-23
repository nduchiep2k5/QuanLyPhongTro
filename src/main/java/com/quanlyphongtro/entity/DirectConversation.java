package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "direct_conversations",
    uniqueConstraints =
        @UniqueConstraint(
            name = "ux_direct_conversation_room_tenant", columnNames = {"room_id", "tenant_id"}),
    indexes = {
      @Index(name = "ix_direct_conversation_tenant_activity", columnList = "tenant_id,last_message_at"),
      @Index(name = "ix_direct_conversation_landlord_activity", columnList = "landlord_id,last_message_at")
    })
public class DirectConversation extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "room_id", nullable = false)
  private Room room;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "tenant_id", nullable = false)
  private Account tenant;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "landlord_id", nullable = false)
  private Account landlord;

  @Column(name = "tenant_read_through_id")
  private Long tenantReadThroughId;

  @Column(name = "landlord_read_through_id")
  private Long landlordReadThroughId;

  @Column(name = "last_message_at")
  private Instant lastMessageAt;
}
