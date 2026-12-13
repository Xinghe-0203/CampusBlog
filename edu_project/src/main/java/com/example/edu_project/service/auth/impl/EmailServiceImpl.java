package com.example.edu_project.service.auth.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.auth.EmailService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Map;
import java.util.Objects;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.time.LocalDate;

/**
 * 邮件服务实现类
 */
@Slf4j
@Service
public class EmailServiceImpl implements EmailService {

    private static final int MAX_DAILY_SEND_COUNT = 10; // 每邮箱每天最大发送次数

    @Autowired
    private JavaMailSender mailSender;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Value("${mail.from:${spring.mail.username:noreply@campusblog.com}}")
    private String fromEmail;

    @Value("${mail.verification.expire-minutes:5}")
    private int expireMinutes;

    @Value("${mail.verification.max-verify-attempts:3}")
    private int maxVerifyAttempts;

    @Value("${mail.verification.send-interval-seconds:60}")
    private int sendIntervalSeconds;

    // 验证码存储: type:email -> VerificationData (分开存储注册和密码重置验证码)
    private final Map<String, VerificationData> verificationStore = new HashMap<>();

    // 所有状态在 verificationStore 锁内读写。发送时不持锁，也不依赖毫秒时间戳作为任务标识。
    private final Set<String> pending = new HashSet<>();

    // 发送时间记录: type:email -> lastSendTime
    private final Map<String, Long> sendTimeStore = new HashMap<>();

    // 已发送及发送中的总次数，登记与失败释放均在短临界区完成。
    private final Map<String, DailySendCount> dailySendCountStore = new HashMap<>();

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int CODE_LENGTH = 6;
    // 易混淆字符排除: 0, O, I, l, 1
    private static final String CODE_CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

    private final ScheduledExecutorService cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "verification-cleanup");
        t.setDaemon(true);
        return t;
    });

    @PostConstruct
    public void init() {
        cleanupExecutor.scheduleAtFixedRate(this::cleanupExpiredVerifications, 1, 1, TimeUnit.MINUTES);
    }

    @PreDestroy
    public void destroy() {
        cleanupExecutor.shutdown();
    }

    private void cleanupExpiredVerifications() {
        synchronized (verificationStore) {
            cleanupLocked();
        }
    }

    private void cleanupLocked() {
        long now = System.currentTimeMillis();
        verificationStore.entrySet().removeIf(entry -> entry.getValue().expireTime() <= now);
        sendTimeStore.entrySet().removeIf(entry -> entry.getValue() + Math.max(60, sendIntervalSeconds) * 1000L <= now);
        LocalDate today = LocalDate.now();
        dailySendCountStore.entrySet().removeIf(entry -> entry.getValue().date().isBefore(today));
    }

    private record VerificationData(String code, long expireTime, int attempts) {
        @Override public String toString() { return "VerificationData[redacted]"; }
    }
    private record DailySendCount(LocalDate date, int count) {}

    @Override
    public boolean sendVerificationCode(String to, VerificationType type) {
        if (to == null || to.isBlank() || to.length() > 100) throw new BusinessException(400, "邮箱地址无效");
        String key = type + ":" + to;
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now();
        synchronized (verificationStore) {
            Long last = sendTimeStore.get(key);
            if (pending.contains(key) || (last != null && now - last < sendIntervalSeconds * 1000L)) {
                throw new BusinessException(429, "发送太频繁，请稍后再试");
            }
            DailySendCount current = dailySendCountStore.get(to);
            int count = current != null && current.date().equals(today) ? current.count() : 0;
            if (count >= MAX_DAILY_SEND_COUNT) throw new BusinessException(429, "该邮箱今日发送次数已用完，请明天再试");
            dailySendCountStore.put(to, new DailySendCount(today, count + 1));
            pending.add(key);
            verificationStore.remove(key);
        }
        String code;
        try {
            code = generateSecureCode();
            sendHtmlEmail(to, code, type == VerificationType.REGISTER
                    ? "校园博客论坛 - 注册验证码" : "校园博客论坛 - 密码找回验证码");
        } catch (RuntimeException error) {
            synchronized (verificationStore) {
                pending.remove(key);
                dailySendCountStore.computeIfPresent(to, (email, current) ->
                        current.date().equals(today) ? new DailySendCount(today, current.count() - 1) : current);
            }
            log.warn("邮件发送失败，未启用验证码: type={}", type);
            throw new BusinessException(500, "邮件发送失败，请稍后重试");
        }
        synchronized (verificationStore) {
            pending.remove(key);
            long sent = System.currentTimeMillis();
            sendTimeStore.put(key, sent);
            verificationStore.put(key, new VerificationData(code, sent + expireMinutes * 60000L, 0));
        }
        return true;
    }

    @Override
    public boolean sendRegisterVerificationCode(String to, String username) {
        if (username == null || username.isBlank()) throw new BusinessException(400, "用户名不能为空");
        if (isEmailRegistered(to)) throw new BusinessException(400, "该邮箱已被注册");
        return sendVerificationCode(to, VerificationType.REGISTER);
    }

    @Override
    public boolean verifyCode(String email, String code, VerificationType type) {
        if (email == null || email.trim().isEmpty() || code == null || code.trim().isEmpty()) {
            throw new BusinessException(400, "邮箱和验证码不能为空");
        }

        String key = type + ":" + email;
        VerificationData data;

        // 同步块保证原子性：先比对，成功则删除并返回true；失败则递增计数
        synchronized (verificationStore) {
            data = verificationStore.get(key);
            if (data == null) {
                throw new BusinessException(400, "验证码已失效，请重新获取");
            }

            if (System.currentTimeMillis() > data.expireTime) {
                verificationStore.remove(key);
                throw new BusinessException(400, "验证码已过期，请重新获取");
            }

            // 同一验证码只能成功使用一次。
            if (Objects.equals(data.code, code)) {
                verificationStore.remove(key);
                return true;
            }

            int currentAttempts = data.attempts() + 1;

            if (currentAttempts >= maxVerifyAttempts) {
                verificationStore.remove(key);
                throw new BusinessException(400, "验证失败次数过多，请重新获取验证码");
            }

            verificationStore.put(key, new VerificationData(data.code(), data.expireTime(), currentAttempts));
            throw new BusinessException(400, "验证码错误，剩余" + (maxVerifyAttempts - currentAttempts) + "次尝试机会");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isEmailRegistered(String email) {
        if (email == null || email.trim().isEmpty()) {
            return false;
        }
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysUser::getEmail, email.trim());
        return sysUserMapper.selectCount(wrapper) > 0;
    }

    /**
     * 生成安全的6位混合验证码（排除易混淆字符）
     */
    private String generateSecureCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CODE_CHARS.charAt(SECURE_RANDOM.nextInt(CODE_CHARS.length())));
        }
        return code.toString();
    }

    /**
     * 发送HTML格式邮件
     */
    private void sendHtmlEmail(String to, String code, String subject) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(to);
            helper.setSubject(subject);

            String htmlContent = buildEmailTemplate(code, subject);
            helper.setText(htmlContent, true);

            mailSender.send(message);
        } catch (MailException | MessagingException e) {
            log.warn("HTML邮件发送失败，尝试发送纯文本邮件");
            try {
                SimpleMailMessage simpleMessage = new SimpleMailMessage();
                simpleMessage.setFrom(fromEmail);
                simpleMessage.setTo(to);
                simpleMessage.setSubject(subject);
                simpleMessage.setText("您的验证码是: " + code + "\n验证码 " + expireMinutes + " 分钟内有效，请勿泄露给他人。\n\n如非本人操作，请忽略此邮件。");
                mailSender.send(simpleMessage);
            } catch (MailException ex) {
                throw new BusinessException(500, "邮件发送失败，请稍后重试");
            }
        }
    }

    /**
     * 构建邮件模板
     */
    private String buildEmailTemplate(String code, String subject) {
        boolean isPasswordReset = subject != null && subject.contains("密码找回");
        String actionText = isPasswordReset ? "密码找回" : "注册";
        return "<!DOCTYPE html>\n" +
                "<html>\n" +
                "<head>\n" +
                "    <meta charset=\"UTF-8\">\n" +
                "    <style>\n" +
                "        body { font-family: 'Microsoft YaHei', Arial, sans-serif; background-color: #f5f5f5; margin: 0; padding: 20px; }\n" +
                "        .container { max-width: 500px; margin: 0 auto; background: #ffffff; border-radius: 8px; overflow: hidden; box-shadow: 0 2px 8px rgba(0,0,0,0.1); }\n" +
                "        .header { background: linear-gradient(135deg, #667eea 0%, #764ba2 100%); color: white; padding: 30px; text-align: center; }\n" +
                "        .header h1 { margin: 0; font-size: 24px; font-weight: 500; }\n" +
                "        .content { padding: 40px 30px; text-align: center; }\n" +
                "        .code-box { background: #f8f9fa; border: 2px dashed #667eea; border-radius: 8px; padding: 20px 40px; display: inline-block; margin: 20px 0; }\n" +
                "        .code { font-size: 32px; font-weight: bold; color: #667eea; letter-spacing: 8px; }\n" +
                "        .tip { color: #666; font-size: 14px; line-height: 1.6; }\n" +
                "        .footer { background: #f5f5f5; color: #999; font-size: 12px; text-align: center; padding: 15px; }\n" +
                "    </style>\n" +
                "</head>\n" +
                "<body>\n" +
                "    <div class=\"container\">\n" +
                "        <div class=\"header\">\n" +
                "            <h1>校园博客论坛</h1>\n" +
                "        </div>\n" +
                "        <div class=\"content\">\n" +
                "            <p>您好，</p>\n" +
                "            <p>您正在进行" + actionText + "操作，请使用以下验证码：</p>\n" +
                "            <div class=\"code-box\">\n" +
                "                <span class=\"code\">" + code + "</span>\n" +
                "            </div>\n" +
                "            <p class=\"tip\">验证码在 <strong>" + expireMinutes + " 分钟</strong> 内有效，请勿泄露给他人。</p>\n" +
                "            <p class=\"tip\">如非本人操作，请忽略此邮件。</p>\n" +
                "        </div>\n" +
                "        <div class=\"footer\">\n" +
                "            <p>此邮件由系统自动发出，请勿回复。</p>\n" +
                "        </div>\n" +
                "    </div>\n" +
                "</body>\n" +
                "</html>";
    }
}