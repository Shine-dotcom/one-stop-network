package com.example.one_stop_network.common.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 新闻正文白名单过滤：挡脚本、事件属性、危险协议，同时不破坏正常排版。 */
class HtmlSanitizerTest {

    @Test void removesScriptTagsAndInlineHandlers() {
        String out = HtmlSanitizer.sanitize(
                "<p onclick=\"alert(1)\">hi</p><script>alert(2)</script><img src=\"/x.png\" onerror=\"alert(3)\">");
        assertFalse(out.contains("<script"), out);
        assertFalse(out.contains("onerror"), out);
        assertFalse(out.contains("onclick"), out);
        assertTrue(out.contains("<p>hi</p>"), out);
        assertTrue(out.contains("src=\"/x.png\""), out);
    }

    @Test void stripsJavascriptAndDataHtmlUrls() {
        String out = HtmlSanitizer.sanitize(
                "<a href=\"javascript:alert(1)\">a</a>"
                        + "<a href=\"java\nscript:alert(2)\">b</a>"
                        + "<a href=\"data:text/html;base64,PHNjcmlwdD4=\">c</a>"
                        + "<img src=\"data:text/html,<script>alert(1)</script>\">");
        assertFalse(out.contains("javascript"), out);
        assertFalse(out.contains("data:text/html"), out);
    }

    @Test void dropsDangerousContainersEntirely() {
        String out = HtmlSanitizer.sanitize(
                "<svg onload=\"alert(1)\"><circle/></svg><iframe src=\"//evil\"></iframe>"
                        + "<object data=\"x\"></object><form action=\"//evil\"><input name=\"p\"></form>");
        assertFalse(out.contains("svg"), out);
        assertFalse(out.contains("iframe"), out);
        assertFalse(out.contains("object"), out);
        assertFalse(out.contains("form"), out);
        assertFalse(out.contains("input"), out);
    }

    @Test void keepsNormalRichTextAndRelativeImages() {
        String html = "<p style=\"text-align: center\"><strong>标题</strong><br>正文<img src=\"/api/news/files/12\" alt=\"图\"></p>"
                + "<ul><li>a</li></ul><table><tr><td colspan=\"2\">x</td></tr></table>";
        String out = HtmlSanitizer.sanitize(html);
        assertTrue(out.contains("<strong>标题</strong>"), out);
        assertTrue(out.contains("text-align: center"), out);
        assertTrue(out.contains("src=\"/api/news/files/12\""), out);
        assertTrue(out.contains("<li>a</li>"), out);
        assertTrue(out.contains("colspan=\"2\""), out);
    }

    @Test void stripsDangerousCssAndUnknownTagsButKeepsText() {
        String out = HtmlSanitizer.sanitize(
                "<div style=\"background:url(javascript:alert(1))\">x</div><font color=\"red\">y</font>");
        assertFalse(out.contains("url("), out);
        assertTrue(out.contains("x"), out);
        assertTrue(out.contains("y"), out);
    }

    @Test void nullAndPlainTextPassThrough() {
        assertNull(HtmlSanitizer.sanitize(null));
        assertEquals("plain", HtmlSanitizer.sanitize("plain"));
    }
}
