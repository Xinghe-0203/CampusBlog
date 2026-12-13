package com.example.edu_project.service.content.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.Topic;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.service.circle.impl.CircleVisibility;
import com.example.edu_project.utils.SecurityUtils;
import com.example.edu_project.mapper.TopicMapper;
import com.example.edu_project.service.content.TopicService;
import com.example.edu_project.utils.HtmlSanitizer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 话题服务实现类
 */
@Service
public class TopicServiceImpl extends ServiceImpl<TopicMapper, Topic> implements TopicService {

    @Autowired
    private HtmlSanitizer htmlSanitizer;

    @Autowired
    private CircleVisibility visibility;

    private Page<Topic> discover(Page<Topic> page, Long topicId, String pattern) {
        var readable = visibility.visibleTo(SecurityUtils.getCurrentUserIdOrNull())
                .eq(CirclePost::getIsDeleted, 0).isNotNull(CirclePost::getTopicIds);
        return baseMapper.discover(page, readable, topicId, pattern);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createTopic(String name, String description) {
        // 校验话题名称
        if (name == null || name.trim().isEmpty()) {
            throw new BusinessException(400, "话题名称不能为空");
        }
        String sanitizedName = htmlSanitizer.sanitizePlainText(name.trim());
        if (sanitizedName.length() > 50) {
            throw new BusinessException(400, "话题名称不能超过50字符");
        }

        // 检查话题是否已存在
        LambdaQueryWrapper<Topic> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Topic::getName, sanitizedName);
        Topic existingTopic = this.getOne(wrapper);
        if (existingTopic != null) {
            throw new BusinessException(400, "话题已存在");
        }

        // 创建话题
        Topic topic = new Topic();
        topic.setName(sanitizedName);
        topic.setDescription(description != null ? htmlSanitizer.sanitizePlainText(description) : null);
        topic.setTrendingScore(0);
        topic.setStatus(1);

        this.save(topic);
        return topic.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Topic> getTopicList(Integer pageNum, Integer pageSize) {
        // 不为总数再次展开所有动态的 JSON，话题本身的可用状态即可确定总数。
        long total = count(new LambdaQueryWrapper<Topic>().eq(Topic::getStatus, 1));
        Page<Topic> page = new Page<>(pageNum, pageSize, total, false);
        return total == 0 ? page : discover(page, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Topic> getHotTopics(int limit) {
        return discover(new Page<>(1, limit, false), null, null).getRecords();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long getOrCreateTopic(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }

        String trimmedName = name.trim();
        // 去除#号
        if (trimmedName.startsWith("#")) {
            trimmedName = trimmedName.substring(1);
        }

        String sanitizedName = htmlSanitizer.sanitizePlainText(trimmedName);

        if (sanitizedName.isEmpty()) {
            return null;
        }

        // 限制话题名称长度
        if (sanitizedName.length() > 50) {
            sanitizedName = sanitizedName.substring(0, 50);
        }

        // 查询已存在的话题
        LambdaQueryWrapper<Topic> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Topic::getName, sanitizedName);
        Topic existingTopic = this.getOne(wrapper);

        if (existingTopic != null) {
            return existingTopic.getId();
        }

        // 创建新话题
        Topic topic = new Topic();
        topic.setName(sanitizedName);
        topic.setDescription(null);
        topic.setTrendingScore(0);
        topic.setStatus(1);

        try {
            this.save(topic);
            return topic.getId();
        } catch (DuplicateKeyException e) {
            // 并发创建时处理唯一约束冲突
            LambdaQueryWrapper<Topic> retryWrapper = new LambdaQueryWrapper<>();
            retryWrapper.eq(Topic::getName, sanitizedName);
            Topic existing = this.getOne(retryWrapper);
            if (existing != null) {
                return existing.getId();
            }
            throw e;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getTopicNamesByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<Topic> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(Topic::getId, ids)
                .eq(Topic::getStatus, 1);
        return this.list(wrapper).stream()
                .map(Topic::getName)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Topic getTopicById(Long topicId) {
        if (topicId == null) throw new BusinessException(404, "话题不存在");
        return discover(new Page<>(1, 1, false), topicId, null).getRecords().stream()
                .findFirst().orElseThrow(() -> new BusinessException(404, "话题不存在"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Topic> searchTopics(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String literal = keyword.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return discover(new Page<>(1, 20, false), null, "%" + literal + "%").getRecords();
    }
}
