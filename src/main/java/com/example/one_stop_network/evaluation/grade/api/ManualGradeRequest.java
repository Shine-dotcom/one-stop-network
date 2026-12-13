package com.example.one_stop_network.evaluation.grade.api;

import java.util.List;

/**
 * 网页端手动录入成绩的请求体。
 *
 * <p>列顺序与「成绩导入模板」.xlsx 完全一致：学号、姓名、课程代码、课程、学分、成绩、备注。
 * 全部按文本接收，便于复用 {@code GradeSheetParser} 的五级制换算、免修/缓考政策口径
 * 与错误行提示；学分、成绩字段也接受 "4" / "93" 这类数字字符串。</p>
 */
public record ManualGradeRequest(String academicYear, String className, String term, List<Row> rows) {

    /** 单条课程成绩；除学号、课程、学分、成绩外均可留空。 */
    public record Row(String studentNumber, String studentName, String courseCode,
                      String courseName, String credit, String score, String note) {}
}
