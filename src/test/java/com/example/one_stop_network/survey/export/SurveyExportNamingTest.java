package com.example.one_stop_network.survey.export;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurveyExportNamingTest {

    private static final Instant NOW = LocalDateTime.of(2026, 11, 30, 20, 53, 21)
            .atZone(ZoneId.of("Asia/Shanghai")).toInstant();

    @Test
    void removesSystemReservedCharacters() {
        assertEquals("问卷统计报表", SurveyExportNaming.sanitize("问卷/统计:报表*?\"<>|"));
        assertEquals("ab", SurveyExportNaming.sanitize(" a\\b "));
    }

    @Test
    void collapsesWhitespaceAndTrimsDots() {
        assertEquals("问卷 统计", SurveyExportNaming.sanitize("  问卷   统计  "));
        assertEquals("问卷", SurveyExportNaming.sanitize("问卷...  "));
    }

    @Test
    void limitsLengthByCodePoint() {
        String longName = "问".repeat(100);
        String sanitized = SurveyExportNaming.sanitize(longName);
        assertEquals(SurveyExportNaming.MAX_BASE_LENGTH, sanitized.codePointCount(0, sanitized.length()));
    }

    @Test
    void emptyOrIllegalOnlyFallsBackToDefaultName() {
        String expected = "满意度调查_20261130_205321";
        assertEquals(expected, SurveyExportNaming.resolveBaseName(null, "满意度调查", NOW));
        assertEquals(expected, SurveyExportNaming.resolveBaseName("   ", "满意度调查", NOW));
        assertEquals(expected, SurveyExportNaming.resolveBaseName("///", "满意度调查", NOW));
        assertEquals("问卷导出_20261130_205321", SurveyExportNaming.resolveBaseName("", "", NOW));
    }

    @Test
    void customNameIsCleanedAndExtensionDeduplicated() {
        assertEquals("我的导出", SurveyExportNaming.resolveBaseName(" 我的/导出.xlsx ", "满意度调查", NOW));
        assertEquals("我的导出", SurveyExportNaming.resolveBaseName("我的:导出?", "满意度调查", NOW));
    }

    @Test
    void sequenceKeepsUnifiedPrefixAndTwoDigitIndex() {
        assertEquals("汇总_01_统计报表.xlsx",
                SurveyExportNaming.withSequence("汇总", 1, "统计报表", ".xlsx"));
        assertEquals("汇总_12_答卷清单.xlsx",
                SurveyExportNaming.withSequence("汇总", 12, "答卷清单", "xlsx"));
    }

    @Test
    void defaultNameKeepsTimestampEvenForLongSurveyTitle() {
        String name = SurveyExportNaming.resolveBaseName("", "问".repeat(200), NOW);
        assertTrue(name.endsWith("_20261130_205321"), name);
        assertTrue(name.codePointCount(0, name.length()) <= SurveyExportNaming.MAX_BASE_LENGTH);
    }

    @Test
    void reservedWindowsNamesGetPrefixed() {
        assertEquals("_CON", SurveyExportNaming.sanitize("CON"));
        assertTrue(SurveyExportNaming.sanitize("LPT1").startsWith("_"));
    }

    @Test
    void withExtensionAcceptsBothForms() {
        assertEquals("a.xlsx", SurveyExportNaming.withExtension("a", ".xlsx"));
        assertEquals("a.xlsx", SurveyExportNaming.withExtension("a", "xlsx"));
    }
}
