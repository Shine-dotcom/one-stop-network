package com.example.one_stop_network.evaluation.grade.service;

import com.example.one_stop_network.common.exception.BizException;

import java.io.InputStream;
import java.util.List;

/**
 * 成绩工作簿统一入口：自动识别两种格式。
 *
 * <ul>
 *   <li>教务系统班级成绩单：课程横向排列，第 3 行为 [类别][学分]；</li>
 *   <li>标准导入模板：学号、课程、学分、成绩逐行录入。</li>
 * </ul>
 *
 * <p>识别结果统一转换为 {@link GradeSheetParser.ParsedSheet}，后续批次落库、学生聚合、
 * 加权平均分/平均学分绩点/综测智育折算分逻辑完全复用。</p>
 */
public class GradeWorkbookParser {
    private final XlsxSheetReader reader = new XlsxSheetReader();
    private final GradeSheetParser longParser = new GradeSheetParser();
    private final TranscriptSheetParser transcriptParser = new TranscriptSheetParser();

    public GradeSheetParser.ParsedSheet parse(InputStream input) {
        List<List<String>> sheet = reader.read(input);
        if (sheet.isEmpty()) throw BizException.badRequest("成绩表为空，请下载模板后填写");
        if (transcriptParser.looksLikeTranscript(sheet)) return transcriptParser.parse(sheet);
        return longParser.parseSheet(sheet);
    }

    /**
     * 网页端手动录入：不经过 .xlsx 文件，直接用与模板一致的表头 + 数据行解析，
     * 与文件导入共用同一套列识别、政策口径（免修/缓考）与绩点校验。
     */
    public GradeSheetParser.ParsedSheet parseSheet(List<List<String>> sheet) {
        return longParser.parseSheet(sheet);
    }
}
