package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.DirectMessageViews.*;
import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DirectMessagingService {
  private static final int HISTORY_PAGE_SIZE = 50;

  private final DirectConversationRepository conversations;
  private final DirectMessageRepository messages;
  private final ListingRepository listings;
  private final AccessService access;
  private final DirectConversationWriter conversationWriter;
  private final DirectMessageRateLimiter rateLimiter;

  @Transactional(readOnly = true)
  public Long startForTenant(Long roomId, Long tenantId) {
    var tenant = access.role(tenantId, Role.TENANT);
    var listing = listings.findByRoomId(roomId).orElseThrow(AccessService::missing);
    if (!AccessService.publicRoom(listing)) throw AccessService.missing();
    var room = listing.getRoom();
    if (room.getLandlord().getId().equals(tenantId)) throw AccessService.forbidden();

    var existing = conversations.findByRoomIdAndTenantId(roomId, tenantId);
    if (existing.isPresent()) return existing.get().getId();

    try {
      return conversationWriter.create(roomId, tenant.getId(), room.getLandlord().getId());
    } catch (DataIntegrityViolationException duplicate) {
      // The database unique key serializes simultaneous starts for the same room and tenant.
      return conversations
          .findByRoomIdAndTenantId(roomId, tenantId)
          .map(DirectConversation::getId)
          .orElseThrow(() -> duplicate);
    }
  }

  @Transactional(readOnly = true)
  public List<InboxItem> inbox(Long accountId) {
    var account = access.role(accountId, Role.TENANT);
    return inboxFor(account, Role.TENANT);
  }

  @Transactional(readOnly = true)
  public List<InboxItem> landlordInbox(Long accountId) {
    var account = access.role(accountId, Role.LANDLORD);
    return inboxFor(account, Role.LANDLORD);
  }

  private List<InboxItem> inboxFor(Account account, Role role) {
    var items =
        role == Role.TENANT
            ? conversations.findTenantInbox(account.getId())
            : conversations.findLandlordInbox(account.getId());
    return items.stream().map(c -> inboxItem(c, account, role)).toList();
  }

  private InboxItem inboxItem(DirectConversation c, Account viewer, Role role) {
    var listing = listings.findByRoomId(c.getRoom().getId()).orElseThrow(AccessService::missing);
    var latest = messages.findFirstByConversationIdOrderByIdDesc(c.getId()).orElse(null);
    Long readThrough = role == Role.TENANT ? c.getTenantReadThroughId() : c.getLandlordReadThroughId();
    long unread =
        messages.countByConversationIdAndSenderIdNotAndIdGreaterThan(
            c.getId(), viewer.getId(), readThrough == null ? 0L : readThrough);
    Account other = role == Role.TENANT ? c.getLandlord() : c.getTenant();
    return new InboxItem(
        c.getId(),
        c.getRoom().getId(),
        listing.getTitle(),
        other.getFullName(),
        latest == null ? "Chưa có tin nhắn" : latest.getBody(),
        latest == null ? c.getCreatedAt() : latest.getCreatedAt(),
        unread,
        readOnly(listing));
  }

  @Transactional(readOnly = true)
  public ThreadPage thread(Long conversationId, Long accountId, int page) {
    if (page < 0 || page > 10000)
      throw new BusinessException(HttpStatus.BAD_REQUEST, "Trang tin nhắn không hợp lệ.");
    var conversation = participantConversation(conversationId, accountId);
    var listing = listings.findByRoomId(conversation.getRoom().getId()).orElseThrow(AccessService::missing);
    var descending =
        messages.findByConversationIdOrderByIdDesc(
            conversationId, PageRequest.of(page, HISTORY_PAGE_SIZE));
    var rows = new ArrayList<>(descending.getContent());
    Collections.reverse(rows);
    var other =
        conversation.getTenant().getId().equals(accountId)
            ? conversation.getLandlord()
            : conversation.getTenant();
    long throughId = rows.isEmpty() ? 0L : rows.getLast().getId();
    var displayed =
        new PageImpl<>(
            rows.stream().map(m -> messageRow(m, accountId)).toList(),
            descending.getPageable(),
            descending.getTotalElements());
    return new ThreadPage(
        conversation.getId(),
        conversation.getRoom().getId(),
        listing.getTitle(),
        other.getFullName(),
        readOnly(listing),
        page == 0,
        throughId,
        displayed);
  }

  @Transactional
  public void send(Long conversationId, Long accountId, String rawBody) {
    var conversation = participantConversation(conversationId, accountId);
    var listing = listings.findByRoomId(conversation.getRoom().getId()).orElseThrow(AccessService::missing);
    if (readOnly(listing))
      throw new BusinessException("Bài đăng đã bị chặn hoặc lưu trữ; cuộc trò chuyện chỉ xem được.");
    if (rawBody == null || rawBody.isBlank())
      throw new BusinessException(HttpStatus.BAD_REQUEST, "Tin nhắn không được để trống.");
    var body = rawBody.strip();
    if (body.codePointCount(0, body.length()) > 2000)
      throw new BusinessException(HttpStatus.BAD_REQUEST, "Tin nhắn tối đa 2.000 ký tự.");

    rateLimiter.check(accountId);
    var sender = accountForParticipant(conversation, accountId);
    var message = new DirectMessage();
    message.setConversation(conversation);
    message.setSender(sender);
    message.setBody(body);
    messages.saveAndFlush(message);
    conversations.updateLastMessageAtIfLater(conversationId, message.getCreatedAt());
  }

  @Transactional(readOnly = true)
  public PollResponse poll(Long conversationId, Long accountId, long afterId) {
    if (afterId < 0)
      throw new BusinessException(HttpStatus.BAD_REQUEST, "Vị trí tin nhắn không hợp lệ.");
    participantConversation(conversationId, accountId);
    var fresh =
        messages.findTop100ByConversationIdAndIdGreaterThanOrderByIdAsc(conversationId, afterId);
    var rows = fresh.stream().map(m -> messageRow(m, accountId)).toList();
    return new PollResponse(rows, rows.isEmpty() ? afterId : rows.getLast().id());
  }

  @Transactional
  public void markRead(Long conversationId, Long accountId, Long throughId) {
    var conversation = participantConversation(conversationId, accountId);
    if (throughId == null || throughId <= 0) return;
    if (messages.findByIdAndConversationId(throughId, conversationId).isEmpty())
      throw new BusinessException(HttpStatus.BAD_REQUEST, "Mốc đã đọc không hợp lệ.");

    if (conversation.getTenant().getId().equals(accountId)) {
      if (conversation.getTenantReadThroughId() == null
          || throughId > conversation.getTenantReadThroughId())
        conversation.setTenantReadThroughId(throughId);
    } else if (conversation.getLandlordReadThroughId() == null
        || throughId > conversation.getLandlordReadThroughId()) {
      conversation.setLandlordReadThroughId(throughId);
    }
  }

  private DirectConversation participantConversation(Long id, Long accountId) {
    var conversation = conversations.findById(id).orElseThrow(AccessService::missing);
    accountForParticipant(conversation, accountId);
    return conversation;
  }

  private Account accountForParticipant(DirectConversation conversation, Long accountId) {
    if (conversation.getTenant().getId().equals(accountId))
      return access.role(accountId, Role.TENANT);
    if (conversation.getLandlord().getId().equals(accountId))
      return access.role(accountId, Role.LANDLORD);
    throw AccessService.forbidden();
  }

  private MessageRow messageRow(DirectMessage message, Long viewerId) {
    return new MessageRow(
        message.getId(),
        message.getSender().getFullName(),
        message.getSender().getId().equals(viewerId),
        message.getBody(),
        message.getCreatedAt());
  }

  private boolean readOnly(Listing listing) {
    return listing.getModerationStatus() == ListingStatus.BLOCKED
        || listing.getModerationStatus() == ListingStatus.ARCHIVED;
  }
}
