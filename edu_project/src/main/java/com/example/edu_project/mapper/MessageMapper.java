package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.edu_project.entity.Message;
import com.example.edu_project.vo.social.ConversationVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 私信 Mapper 接口
 */
@Mapper
public interface MessageMapper extends BaseMapper<Message> {

    // 排名时不读取私信正文。每个对话只回表取最新一条，未读数和总数不受消息时间、总量限制。
    @Select("""
            SELECT ranked.partner_id AS conversationId, latest.content AS lastMessage,
                   ranked.create_time AS lastMessageTime, ranked.unread_count AS unreadCount,
                   ranked.message_count AS messageCount
            FROM (
                SELECT pairs.*,
                       ROW_NUMBER() OVER (PARTITION BY partner_id ORDER BY create_time DESC, id DESC) AS seq,
                       SUM(unread) OVER (PARTITION BY partner_id) AS unread_count,
                       COUNT(*) OVER (PARTITION BY partner_id) AS message_count
                FROM (
                    SELECT id, create_time, sender_id AS partner_id,
                           CASE WHEN is_read = 0 THEN 1 ELSE 0 END AS unread
                    FROM blog_message WHERE receiver_id = #{userId} AND is_deleted = 0
                    UNION ALL
                    SELECT id, create_time, receiver_id AS partner_id, 0 AS unread
                    FROM blog_message WHERE sender_id = #{userId} AND is_deleted = 0
                ) pairs
            ) ranked
            JOIN blog_message latest ON latest.id = ranked.id AND latest.is_deleted = 0
            WHERE ranked.seq = 1
            ORDER BY ranked.create_time DESC, ranked.id DESC
            """)
    List<ConversationVO> conversations(@Param("userId") Long userId);
}
