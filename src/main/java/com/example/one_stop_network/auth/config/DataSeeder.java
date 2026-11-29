package com.example.one_stop_network.auth.config;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.entity.NewsColumn;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.repository.NewsColumnRepository;
import com.example.one_stop_network.news.repository.NewsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * 演示数据初始化（幂等）：
 * - 账号：superadmin（超级管理员）、admin（普通管理员）、student（学生）
 * - 栏目：校园新闻 / 通知公告 / 活动风采
 * - 示例新闻：两篇已发布 + 一篇学生草稿
 *
 * 超级管理员同时具备三级审核角色，便于在只有三个账号时完整演示审核链路。
 */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final NewsColumnRepository columnRepository;
    private final NewsRepository newsRepository;
    private final PasswordEncoder passwordEncoder;

    public DataSeeder(UserRepository userRepository,
                      NewsColumnRepository columnRepository,
                      NewsRepository newsRepository,
                      PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.columnRepository = columnRepository;
        this.newsRepository = newsRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        User superAdmin = seedUser("superadmin", "系统管理员",
                "ROLE_SUPER_ADMIN,ROLE_ADMIN,ROLE_STUDENT,ROLE_TEACHER,ROLE_SCHOOL_LEADER");
        User admin = seedUser("admin", "张老师",
                "ROLE_ADMIN,ROLE_TEACHER");
        User student = seedUser("student", "林小满",
                "ROLE_STUDENT");

        NewsColumn campus = seedColumn("校园新闻", "学校要闻与校园动态", 1);
        NewsColumn notice = seedColumn("通知公告", "面向全校的通知与公告", 2);
        NewsColumn activity = seedColumn("活动风采", "学生社区活动展示", 3);

        if (newsRepository.count() == 0) {
            seedNews(campus, notice, activity, superAdmin, student);
            log.info("已初始化示例新闻数据");
        }
    }

    private User seedUser(String username, String displayName, String authorities) {
        return userRepository.findByUsername(username).orElseGet(() -> {
            User user = new User();
            user.setUsername(username);
            user.setPassword(passwordEncoder.encode("123456"));
            user.setDisplayName(displayName);
            user.setAuthorities(authorities);
            user.setEnabled(true);
            log.info("已创建演示账号 {} / 123456", username);
            return userRepository.save(user);
        });
    }

    private NewsColumn seedColumn(String name, String description, int sortOrder) {
        return columnRepository.findByName(name).orElseGet(() -> {
            NewsColumn column = new NewsColumn();
            column.setName(name);
            column.setDescription(description);
            column.setSortOrder(sortOrder);
            column.setEnabled(true);
            return columnRepository.save(column);
        });
    }

    private void seedNews(NewsColumn campus, NewsColumn notice, NewsColumn activity,
                          User superAdmin, User student) {
        createPublished(campus,
                "我校学子在省级大学生创新创业大赛中获佳绩",
                "近日，省级大学生创新创业大赛落下帷幕，我校代表队凭借扎实的专业能力与出色的现场表现，荣获一等奖两项、二等奖三项。",
                "<p>近日，省级大学生创新创业大赛落下帷幕。我校代表队围绕智慧校园、绿色能源等方向提交了多个项目，最终荣获一等奖两项、二等奖三项。</p><p>参赛同学表示，比赛不仅锻炼了实践能力，也加深了对团队协作与项目管理的理解。学校将持续完善创新创业支持体系，为同学们提供更多展示舞台。</p>",
                student, superAdmin);
        createPublished(notice,
                "关于 2026 年秋季学期学生社区服务安排的通知",
                "为方便同学们办理各项事务，学生社区服务中心本学期继续提供一站式服务，现将开放时间与办理事项通知如下。",
                "<p>各位同学：</p><p>学生社区服务中心本学期开放时间为周一至周五 8:30—17:30，可办理证明开具、宿舍报修、活动场地申请等业务。</p><p>如有疑问，请通过社区平台消息中心咨询。</p>",
                student, superAdmin);

        News draft = new News();
        draft.setTitle("周末观影活动报名（草稿）");
        draft.setSummary("本周六晚学生社区将组织露天观影活动，欢迎报名。");
        draft.setContent("时间：本周六 19:00\n地点：学生社区中心广场\n影片：《寻梦环游记》");
        draft.setColumn(activity);
        draft.setStatus(NewsStatus.DRAFT);
        draft.setAuthorId(student.getId());
        draft.setAuthorName(student.getDisplayName());
        newsRepository.save(draft);
    }

    private void createPublished(NewsColumn column, String title, String summary, String content,
                                 User author, User publisher) {
        News news = new News();
        news.setTitle(title);
        news.setSummary(summary);
        news.setContent(content);
        news.setColumn(column);
        news.setStatus(NewsStatus.PUBLISHED);
        news.setAuthorId(author.getId());
        news.setAuthorName(author.getDisplayName());
        news.setPublisherId(publisher.getId());
        news.setPublisherName(publisher.getDisplayName());
        news.setPublishTime(Instant.now().minusSeconds(3600));
        newsRepository.save(news);
    }
}
