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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 演示数据初始化（幂等）：
 * - 固定栏目：10 个内置栏目（校园新闻 / 通知公告 / 活动风采 / 党建思政 / 学风建设 /
 *   评奖评优 / 就业创业 / 社区服务 / 心理健康 / 安全稳定），生产环境同样会补齐；
 * - 账号：superadmin（超级管理员）、admin（普通管理员）、student（学生）
 * - 示例新闻：两篇已发布 + 一篇学生草稿
 *
 * 超级管理员同时具备三级审核角色，便于在只有三个账号时完整演示审核链路。
 */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    /** 固定栏目：名称、简介、排序。顺序即前台导航顺序，是产品信息架构的一部分。 */
    private static final List<ColumnSeed> FIXED_COLUMNS = List.of(
            new ColumnSeed("校园新闻", "学校要闻与校园动态", 1),
            new ColumnSeed("通知公告", "面向全校的通知与公告", 2),
            new ColumnSeed("活动风采", "学生社区活动展示", 3),
            new ColumnSeed("党建思政", "党支部动态、主题教育与理论学习", 4),
            new ColumnSeed("学风建设", "学业帮扶、竞赛获奖与考研榜样", 5),
            new ColumnSeed("评奖评优", "综测结果、奖学金与评优公示", 6),
            new ColumnSeed("就业创业", "招聘信息、实习岗位与双创项目", 7),
            new ColumnSeed("社区服务", "宿舍管理、报修与一站式办事指南", 8),
            new ColumnSeed("心理健康", "心理活动、情绪自助与咨询预约", 9),
            new ColumnSeed("安全稳定", "反诈防骗、消防与安全教育", 10)
    );

    private final UserRepository userRepository;
    private final NewsColumnRepository columnRepository;
    private final NewsRepository newsRepository;
    private final PasswordEncoder passwordEncoder;

    /** 是否写入演示数据（账号/栏目/新闻）。生产环境应设为 false，只保留一个超级管理员。 */
    // 注意：.env 是 properties 文件，键名不会做「下划线转点号」的宽松绑定，
    // 因此这里同时接受点号写法与部署脚本使用的 APP_DEMO_SEED_ENABLED。
    @Value("${app.demo-seed.enabled:${APP_DEMO_SEED_ENABLED:true}}")
    private boolean demoSeedEnabled;

    /** 演示数据关闭时用于初始化超级管理员的一次性密码；留空则不创建账号。 */
    @Value("${app.seed.superadmin-password:${APP_SEED_SUPERADMIN_PASSWORD:}}")
    private String seedSuperAdminPassword;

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
        // 固定栏目属于产品内置的信息架构，与演示开关无关：生产环境也要补齐
        List<NewsColumn> columns = seedFixedColumns();
        log.info("固定栏目已就绪：{}", columns.stream().map(NewsColumn::getName).toList());

        if (!demoSeedEnabled) {
            seedSuperAdminOnly();
            return;
        }

        log.warn("演示数据已启用：将创建含弱口令 123456 的演示账号（superadmin/admin/student）。"
                + "生产环境必须设置 APP_DEMO_SEED_ENABLED=false");

        User superAdmin = seedUser("superadmin", "系统管理员",
                "ROLE_SUPER_ADMIN,ROLE_ADMIN,ROLE_STUDENT,ROLE_TEACHER,ROLE_SCHOOL_LEADER");
        User admin = seedUser("admin", "张老师",
                "ROLE_ADMIN,ROLE_TEACHER");
        User student = seedUser("student", "林小满",
                "ROLE_STUDENT");

        // 顺序与 FIXED_COLUMNS 一致，示例新闻固定挂在前三个栏目上
        NewsColumn campus = columns.get(0);
        NewsColumn notice = columns.get(1);
        NewsColumn activity = columns.get(2);

        if (newsRepository.count() == 0) {
            seedNews(campus, notice, activity, superAdmin, student);
            log.info("已初始化示例新闻数据");
        }
    }

    /**
     * 生产模式：库中没有任何超级管理员时，用 app.seed.superadmin-password 创建一个。
     * 已存在则什么都不做（不覆盖密码、不补建其他账号/栏目/新闻）。
     */
    private void seedSuperAdminOnly() {
        if (userRepository.findByUsername("superadmin").isPresent()) {
            log.info("超级管理员已存在，跳过初始化");
            return;
        }
        if (seedSuperAdminPassword == null || seedSuperAdminPassword.isBlank()) {
            log.warn("未配置 app.seed.superadmin-password，且库中没有超级管理员；跳过账号初始化");
            return;
        }
        User user = new User();
        user.setUsername("superadmin");
        user.setPassword(passwordEncoder.encode(seedSuperAdminPassword));
        user.setDisplayName("系统管理员");
        user.setAuthorities("ROLE_SUPER_ADMIN,ROLE_ADMIN,ROLE_STUDENT,ROLE_TEACHER,ROLE_SCHOOL_LEADER");
        user.setEnabled(true);
        // 初始密码来自部署机上的 secret 文件，第一次登录必须改掉，避免“部署完就长期用初始口令”
        user.setMustChangePassword(true);
        user.setPasswordChangedAt(null);
        userRepository.save(user);
        log.warn("已创建超级管理员 superadmin（初始密码来自 app.seed.superadmin-password），"
                + "首次登录将被强制修改密码");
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

    private List<NewsColumn> seedFixedColumns() {
        return FIXED_COLUMNS.stream().map(this::seedColumn).toList();
    }

    /**
     * 按名称幂等补齐固定栏目：已存在则只补 builtin 标记和空白简介，
     * 不覆盖管理员改过的简介、排序与启停状态。
     */
    private NewsColumn seedColumn(ColumnSeed seed) {
        return columnRepository.findByName(seed.name()).map(existing -> {
            boolean changed = false;
            if (!Boolean.TRUE.equals(existing.getBuiltin())) {
                existing.setBuiltin(true);
                changed = true;
            }
            if (existing.getDescription() == null || existing.getDescription().isBlank()) {
                existing.setDescription(seed.description());
                changed = true;
            }
            return changed ? columnRepository.save(existing) : existing;
        }).orElseGet(() -> {
            NewsColumn column = new NewsColumn();
            column.setName(seed.name());
            column.setDescription(seed.description());
            column.setSortOrder(seed.sortOrder());
            column.setEnabled(true);
            column.setBuiltin(true);
            return columnRepository.save(column);
        });
    }

    /** 固定栏目定义（后台可改顺序/简介/启停，不可删除或改名） */
    private record ColumnSeed(String name, String description, int sortOrder) {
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
