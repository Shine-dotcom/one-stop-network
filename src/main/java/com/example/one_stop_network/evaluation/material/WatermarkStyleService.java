package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;

/** 水印样式配置：全站唯一，仅管理员可读写。 */
@Service
public class WatermarkStyleService {
    private static final Set<String> POSITIONS = Set.of(
            "TILE", "CENTER", "TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT");
    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    public record Input(String position, Integer opacity, Integer fontSize, Integer angle,
                        String color, Integer tileGap, String extraText) {}

    private final WatermarkStyleRepository repository;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;

    public WatermarkStyleService(WatermarkStyleRepository repository, EvaluationAccess access,
                                 EvaluationAuditService auditLog) {
        this.repository = repository;
        this.access = access;
        this.auditLog = auditLog;
    }

    @Transactional
    public WatermarkStyle current() {
        return repository.findById(WatermarkStyle.SINGLETON_ID).orElseGet(() -> repository.save(new WatermarkStyle()));
    }

    @Transactional
    public WatermarkStyle update(Input in) {
        // 水印样式属于管理员配置项，辅导员不在授权范围内（见 EvaluationAccess）。
        access.requireAdmin();
        if (in == null) throw BizException.badRequest("缺少水印样式参数");
        WatermarkStyle style = repository.findById(WatermarkStyle.SINGLETON_ID).orElseGet(WatermarkStyle::new);
        var before = AuditSnapshots.watermarkStyle(style);
        style.setPosition(validatePosition(in.position()));
        style.setOpacity(range(in.opacity(), 18, 5, 60, "水印透明度"));
        style.setFontSize(range(in.fontSize(), 28, 8, 72, "水印字号"));
        style.setAngle(range(in.angle(), -30, -90, 90, "平铺角度"));
        style.setTileGap(range(in.tileGap(), 48, 0, 400, "平铺间距"));
        style.setColor(validateColor(in.color()));
        style.setExtraText(optionalText(in.extraText()));
        style.setUpdatedAt(Instant.now());
        style.setUpdatedBy(access.current().name());
        WatermarkStyle saved = repository.save(style);
        var after = AuditSnapshots.watermarkStyle(saved);
        auditLog.record(AuditEntry.of(AuditOperation.UPDATE_WATERMARK_STYLE)
                .object(AuditObjectType.WATERMARK_STYLE, WatermarkStyle.SINGLETON_ID)
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason("管理员修改全站水印样式"));
        return saved;
    }

    @Transactional(readOnly = true)
    public WatermarkStyle viewForAdmin() {
        access.requireAdmin();
        return repository.findById(WatermarkStyle.SINGLETON_ID).orElseGet(WatermarkStyle::new);
    }

    public WatermarkClient.Style toClientStyle(WatermarkStyle style) {
        return new WatermarkClient.Style(style.getPosition(), style.getOpacity(), style.getFontSize(),
                style.getAngle(), style.getColor(), style.getTileGap());
    }

    private static String validatePosition(String value) {
        String position = value == null ? "" : value.trim().toUpperCase();
        if (!POSITIONS.contains(position)) throw BizException.badRequest("水印位置仅支持整页平铺、居中或四角");
        return position;
    }

    private static int range(Integer value, int fallback, int min, int max, String name) {
        int number = value == null ? fallback : value;
        if (number < min || number > max) throw BizException.badRequest(name + "应在 " + min + " 到 " + max + " 之间");
        return number;
    }

    private static String validateColor(String value) {
        String color = value == null ? "#C81E1E" : value.trim().toUpperCase();
        if (!COLOR.matcher(color).matches()) throw BizException.badRequest("水印颜色应为 #RRGGBB 格式");
        return color;
    }

    private static String optionalText(String value) {
        if (value == null) return "";
        String text = value.trim();
        if (text.length() > 128) throw BizException.badRequest("附加说明不能超过 128 个字符");
        return text;
    }
}
