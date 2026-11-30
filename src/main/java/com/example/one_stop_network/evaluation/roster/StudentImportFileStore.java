package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 学生导入文件留存。
 *
 * <p>按 SHA-256 命名落盘，同一文件重复上传不会产生多份副本；文件不对外提供下载，
 * 仅在审计追溯或人工核对错误明细时由运维读取。落盘失败不阻断导入，
 * 只在日志中告警——文件标识（SHA-256）与逐行错误明细始终留在数据库中。</p>
 */
@Component
public class StudentImportFileStore {

    private static final Logger log = LoggerFactory.getLogger(StudentImportFileStore.class);

    @Value("${evaluation.roster.storage-dir:./data/student-imports}")
    private String storageDir = "./data/student-imports";

    public String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (Exception ex) {
            throw new IllegalStateException("计算文件摘要失败", ex);
        }
    }

    /** 返回留存路径；写失败时返回 null，导入流程继续。 */
    public String store(String sha256, byte[] content) {
        try {
            Path dir = Path.of(storageDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path target = dir.resolve(sha256 + ".xlsx").normalize();
            if (!target.startsWith(dir)) throw BizException.badRequest("非法的留存路径");
            if (!Files.exists(target)) Files.write(target, content, StandardOpenOption.CREATE_NEW);
            return target.toString();
        } catch (IOException | RuntimeException ex) {
            log.warn("学生导入文件留存失败（不影响导入结果）：{}", ex.getMessage());
            return null;
        }
    }
}
