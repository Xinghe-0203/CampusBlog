package com.example.edu_project.service.social.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.UserStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.Message;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.MessageMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.social.MessageService;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.utils.HtmlSanitizer;
import com.example.edu_project.utils.TimeUtils;
import com.example.edu_project.utils.UserConverter;
import com.example.edu_project.vo.social.ConversationVO;
import com.example.edu_project.vo.social.MessageVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 私信服务实现类
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class MessageServiceImpl extends ServiceImpl<MessageMapper, Message> implements MessageService {

    private final SysUserMapper sysUserMapper;
    private final NotificationService notificationService;
    private final HtmlSanitizer htmlSanitizer;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MessageVO sendMessage(Long senderId, Long receiverId, String content) {
        if (senderId == null) {
            throw new BusinessException(401, "请先登录");
        }
        if (receiverId == null) {
            throw new BusinessException(400, "接收者ID不能为空");
        }
        if (Objects.equals(senderId, receiverId)) {
            throw new BusinessException(400, "不能给自己发私信");
        }
        if (content == null || content.trim().isEmpty()) {
            throw new BusinessException(400, "私信内容不能为空");
        }
        if (content.length() > 2000) {
            throw new BusinessException(400, "私信内容不能超过2000字符");
        }

        // 校验接收者是否存在且未被封禁
        SysUser receiver = sysUserMapper.selectById(receiverId);
        if (receiver == null) {
            throw new BusinessException(404, "用户不存在");
        }
        if (receiver.getStatus() != null && receiver.getStatus() == UserStatus.DISABLED.getValue()) {
            throw new BusinessException(400, "该用户已被封禁，无法发送私信");
        }
        SysUser sender = sysUserMapper.selectById(senderId);

        // 创建私信
        Message message = new Message();
        message.setSenderId(senderId);
        message.setReceiverId(receiverId);
        String text = htmlSanitizer.sanitizePlainText(content);
        if (text == null || text.isBlank()) throw new BusinessException(400, "私信内容不能为空");
        message.setContent(text);
        message.setIsRead(0);

        this.save(message);

        log.info("[AUDIT] 私信发送: messageId={}, senderId={}, receiverId={}, contentLength={}",
                message.getId(), senderId, receiverId, content.length());

        if (sender != null) {
            // 通知和私信在同一个事务内写入，避免 afterCommit 阶段在已提交的连接上丢失通知。
            notificationService.sendNotification("MESSAGE", "收到新私信",
                    sender.getNickname() + " 给你发送了一条私信", senderId, receiverId,
                    "MESSAGE", message.getId());
        }
        return toMessage(message, sender, receiver);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MessageVO> getReceivedMessages(Integer pageNum, Integer pageSize, Long userId) {
        return pageMessages(pageNum, pageSize, new LambdaQueryWrapper<Message>()
                .eq(Message::getReceiverId, userId), false);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MessageVO> getSentMessages(Integer pageNum, Integer pageSize, Long userId) {
        return pageMessages(pageNum, pageSize, new LambdaQueryWrapper<Message>()
                .eq(Message::getSenderId, userId), false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markAsRead(Long messageId, Long userId) {
        Message message = this.getById(messageId);
        if (message == null) {
            throw new BusinessException(404, "私信不存在");
        }
        // 接收者才能标记已读
        if (!Objects.equals(message.getReceiverId(), userId)) {
            throw new BusinessException(403, "无权操作此私信");
        }
        lambdaUpdate().eq(Message::getId, messageId)
                .eq(Message::getReceiverId, userId)
                .eq(Message::getIsRead, 0)
                .set(Message::getIsRead, 1).update();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMessage(Long messageId, Long userId) {
        Message message = this.getById(messageId);
        if (message == null) {
            throw new BusinessException(404, "私信不存在");
        }
        // 发送者或接收者都可以删除
        if (!Objects.equals(message.getSenderId(), userId) && !Objects.equals(message.getReceiverId(), userId)) {
            throw new BusinessException(403, "无权删除此私信");
        }
        // 逻辑删除
        this.removeById(messageId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markConversationAsRead(Long userId, Long partnerUserId) {
        // 标记用户收到的未读消息为已读
        lambdaUpdate().set(Message::getIsRead, 1)
                .eq(Message::getReceiverId, userId)
                .eq(Message::getSenderId, partnerUserId)
                .eq(Message::getIsRead, 0)
                .update();
    }

    @Override
    @Transactional(readOnly = true)
    public Long getUnreadCount(Long userId) {
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Message::getReceiverId, userId)
               .eq(Message::getIsRead, 0);
        return this.count(wrapper);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConversationVO> getConversations(Long userId) {
        List<ConversationVO> conversations = baseMapper.conversations(userId);
        Map<Long, SysUser> users = usersById(conversations.stream().map(ConversationVO::getConversationId).toList());
        for (ConversationVO conversation : conversations) {
            conversation.setUser(UserConverter.toUserVO(users.get(conversation.getConversationId())));
            conversation.setTimeAgo(TimeUtils.getTimeAgo(conversation.getLastMessageTime()));
        }
        return conversations;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MessageVO> getConversationMessages(Long userId, Long partnerUserId, Integer pageNum, Integer pageSize) {
        return pageMessages(pageNum, pageSize, new LambdaQueryWrapper<Message>().and(w -> w
                .eq(Message::getSenderId, userId).eq(Message::getReceiverId, partnerUserId)
                .or()
                .eq(Message::getSenderId, partnerUserId).eq(Message::getReceiverId, userId)), true);
    }

    private Page<MessageVO> pageMessages(int pageNum, int pageSize, LambdaQueryWrapper<Message> criteria,
                                         boolean chronological) {
        Page<Message> messages = page(new Page<>(pageNum, pageSize),
                criteria.orderByDesc(Message::getCreateTime, Message::getId));
        Page<MessageVO> page = new Page<>(messages.getCurrent(), messages.getSize(), messages.getTotal());
        Set<Long> ids = new HashSet<>();
        for (Message m : messages.getRecords()) {
            ids.add(m.getSenderId());
            ids.add(m.getReceiverId());
        }
        Map<Long, SysUser> users = usersById(new ArrayList<>(ids));
        List<MessageVO> result = new ArrayList<>(messages.getRecords().size());
        for (Message m : messages.getRecords()) {
            result.add(toMessage(m, users.get(m.getSenderId()), users.get(m.getReceiverId())));
        }
        if (chronological) Collections.reverse(result);
        page.setRecords(result);
        return page;
    }

    private Map<Long, SysUser> usersById(List<Long> ids) {
        Map<Long, SysUser> users = new HashMap<>();
        for (int start = 0; start < ids.size(); start += 400) {
            List<Long> batch = ids.subList(start, Math.min(ids.size(), start + 400));
            sysUserMapper.selectBatchIds(batch).forEach(u -> users.put(u.getId(), u));
        }
        return users;
    }

    private static MessageVO toMessage(Message message, SysUser sender, SysUser receiver) {
        MessageVO vo = new MessageVO();
        BeanUtils.copyProperties(message, vo);
        vo.setTimeAgo(TimeUtils.getTimeAgo(message.getCreateTime()));
        vo.setSender(UserConverter.toUserVO(sender));
        vo.setReceiver(UserConverter.toUserVO(receiver));
        return vo;
    }
}
