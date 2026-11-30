package com.example.one_stop_network.evaluation.material;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * 全站唯一的水印样式配置（id 固定为 1），由管理员统一维护，学生不可修改或关闭。
 */
@Entity
@Table(name = "evaluation_watermark_style")
public class WatermarkStyle {
    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id = SINGLETON_ID;

    /** TILE / CENTER / TOP_LEFT / TOP_RIGHT / BOTTOM_LEFT / BOTTOM_RIGHT */
    @Column(nullable = false, length = 32)
    private String position = "TILE";

    /** 不透明度百分比，5~60。 */
    @Column(nullable = false)
    private int opacity = 18;

    /** 相对 1000px 短边的字号，服务端会按材料尺寸等比换算。 */
    @Column(nullable = false)
    private int fontSize = 28;

    /** 平铺角度，-90~90。 */
    @Column(nullable = false)
    private int angle = -30;

    @Column(nullable = false, length = 16)
    private String color = "#C81E1E";

    /** 平铺间距，相对 1000px 短边的像素。 */
    @Column(nullable = false)
    private int tileGap = 48;

    /** 可追加的说明文字，例如“仅供本学年综测审核使用”。 */
    @Column(length = 128)
    private String extraText = "仅供本学年综测审核使用";

    private Instant updatedAt;
    @Column(length = 64)
    private String updatedBy;

    public Long getId() { return id; }
    public String getPosition() { return position; }
    public void setPosition(String position) { this.position = position; }
    public int getOpacity() { return opacity; }
    public void setOpacity(int opacity) { this.opacity = opacity; }
    public int getFontSize() { return fontSize; }
    public void setFontSize(int fontSize) { this.fontSize = fontSize; }
    public int getAngle() { return angle; }
    public void setAngle(int angle) { this.angle = angle; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public int getTileGap() { return tileGap; }
    public void setTileGap(int tileGap) { this.tileGap = tileGap; }
    public String getExtraText() { return extraText; }
    public void setExtraText(String extraText) { this.extraText = extraText; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
}
