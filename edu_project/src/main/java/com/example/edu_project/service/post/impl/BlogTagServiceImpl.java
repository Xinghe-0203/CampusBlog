package com.example.edu_project.service.post.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.BlogTag;
import com.example.edu_project.mapper.BlogTagMapper;
import com.example.edu_project.service.post.BlogTagService;
import com.example.edu_project.utils.HtmlSanitizer;
import com.example.edu_project.utils.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;

/**
 * 标签服务实现类
 */
@Service
public class BlogTagServiceImpl extends ServiceImpl<BlogTagMapper, BlogTag> implements BlogTagService {

    @Autowired
    private HtmlSanitizer htmlSanitizer;

    @Override
    @Transactional(readOnly = true)
    public List<BlogTag> listAllTags() {
        LambdaQueryWrapper<BlogTag> wrapper = new LambdaQueryWrapper<>();
        wrapper.orderByAsc(BlogTag::getName);
        return this.list(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BlogTag createTag(String name) {
        return resolve(name, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long getOrCreateTag(String name) {
        if (name == null || name.isBlank()) return null;
        return resolve(name, true).getId();
    }

    private BlogTag resolve(String name, boolean reuse) {
        if (name == null || name.isBlank()) throw new BusinessException(400, "标签名称不能为空");
        String value = htmlSanitizer.sanitizePlainText(name.trim());
        if (value.isBlank() || value.length() > 20) throw new BusinessException(400, "标签名称应为1至20个字符");
        var byName = new LambdaQueryWrapper<BlogTag>().eq(BlogTag::getName, value);
        BlogTag existing = getOne(byName);
        if (existing != null) {
            if (reuse) return existing;
            throw new BusinessException(409, "标签已存在");
        }
        BlogTag tag = new BlogTag();
        tag.setName(value);
        try {
            save(tag);
            return tag;
        } catch (DuplicateKeyException e) {
            // A concurrently inserted row may now be visible; a deleted tag
            // must not be silently reactivated or dereferenced as null.
            if (reuse) {
                existing = getOne(byName);
                if (existing != null) return existing;
            }
            throw new BusinessException(409, "标签名已被占用，请刷新或使用其他名称");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteTag(Long tagId) {
        if (!SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "仅管理员可删除标签");
        }
        BlogTag tag = this.getById(tagId);
        if (tag == null) {
            throw new BusinessException(404, "标签不存在");
        }
        this.removeById(tagId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlogTag> searchTags(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<BlogTag> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(BlogTag::getName, keyword.trim())
               .orderByAsc(BlogTag::getName);
        return this.list(wrapper);
    }
}