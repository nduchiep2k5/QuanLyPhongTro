package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.DirectConversation;
import com.quanlyphongtro.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DirectConversationWriter {
  private final DirectConversationRepository conversations;
  private final RoomRepository rooms;
  private final AccountRepository accounts;

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public Long create(Long roomId, Long tenantId, Long landlordId) {
    var conversation = new DirectConversation();
    conversation.setRoom(rooms.getReferenceById(roomId));
    conversation.setTenant(accounts.getReferenceById(tenantId));
    conversation.setLandlord(accounts.getReferenceById(landlordId));
    return conversations.saveAndFlush(conversation).getId();
  }
}
