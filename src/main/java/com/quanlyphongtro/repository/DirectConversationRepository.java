package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.DirectConversation;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.Instant;

public interface DirectConversationRepository extends JpaRepository<DirectConversation, Long> {
  Optional<DirectConversation> findByRoomIdAndTenantId(Long roomId, Long tenantId);

  long countByRoomIdAndTenantId(Long roomId, Long tenantId);

  @Modifying
  @Query(
      "update DirectConversation c set c.lastMessageAt = :sentAt "
          + "where c.id = :conversationId and "
          + "(c.lastMessageAt is null or c.lastMessageAt < :sentAt)")
  int updateLastMessageAtIfLater(
      @Param("conversationId") Long conversationId, @Param("sentAt") Instant sentAt);

  @Query(
      "select c from DirectConversation c join fetch c.room r join fetch r.landlord "
          + "where c.tenant.id = :accountId "
          + "order by coalesce(c.lastMessageAt, c.createdAt) desc, c.id desc")
  List<DirectConversation> findTenantInbox(@Param("accountId") Long accountId);

  @Query(
      "select c from DirectConversation c join fetch c.room r join fetch r.landlord "
          + "where c.landlord.id = :accountId "
          + "order by coalesce(c.lastMessageAt, c.createdAt) desc, c.id desc")
  List<DirectConversation> findLandlordInbox(@Param("accountId") Long accountId);
}
