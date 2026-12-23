package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.DirectMessage;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface DirectMessageRepository extends JpaRepository<DirectMessage, Long> {
  Page<DirectMessage> findByConversationIdOrderByIdDesc(Long conversationId, Pageable pageable);

  List<DirectMessage> findTop100ByConversationIdAndIdGreaterThanOrderByIdAsc(
      Long conversationId, Long afterId);

  Optional<DirectMessage> findFirstByConversationIdOrderByIdDesc(Long conversationId);

  Optional<DirectMessage> findByIdAndConversationId(Long id, Long conversationId);

  long countByConversationIdAndSenderIdNotAndIdGreaterThan(
      Long conversationId, Long viewerId, Long readThroughId);

  @Query("select max(m.id) from DirectMessage m where m.conversation.id = :conversationId")
  Long latestId(@Param("conversationId") Long conversationId);
}
