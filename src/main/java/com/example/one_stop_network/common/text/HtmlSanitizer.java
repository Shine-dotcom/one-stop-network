package com.example.one_stop_network.common.text;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 富文本白名单过滤（防存储型 XSS）。
 *
 * <p>新闻正文是唯一以 {@code v-html} 渲染的用户内容，必须服务端清洗：
 * 学生提交的 {@code <script>} / {@code <img onerror>} 会在审核老师和管理员浏览器里执行，
 * 直接拿走会话（HttpOnly 只能保护 Cookie 不被 JS 读，不能阻止用会话发起请求）。</p>
 *
 * <p>策略：标签白名单 + 属性白名单 + URL 协议校验，危险元素整段删除，其余非白名单标签解包保留文字。
 * 前端 CSP 只是第二道防线，安卓 WebView 直连后端时没有 CSP，所以清洗必须在服务端。</p>
 */
public final class HtmlSanitizer {

    private static final Set<String> ALLOWED_TAGS = Set.of(
            "p", "br", "hr", "strong", "b", "em", "i", "u", "s", "del", "ins", "mark", "small",
            "sub", "sup", "ul", "ol", "li", "a", "img", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "code", "pre", "span", "div",
            "table", "thead", "tbody", "tfoot", "tr", "td", "th", "caption",
            "figure", "figcaption");

    /** 整段删除（连同内容）：这些标签要么能执行脚本，要么能外链/覆盖页面。 */
    private static final String DROP_SELECTOR = String.join(",",
            "script", "style", "iframe", "frame", "frameset", "object", "embed", "applet",
            "form", "input", "button", "textarea", "select", "option", "label",
            "link", "meta", "base", "template", "svg", "math", "noscript", "title", "head");

    private static final Set<String> ALLOWED_ATTRS = Set.of(
            "href", "src", "alt", "title", "style", "class", "target", "rel",
            "colspan", "rowspan", "width", "height");

    private HtmlSanitizer() {
    }

    /** 清洗富文本；null/空白原样返回。 */
    public static String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return html;
        }
        Document doc = Jsoup.parseBodyFragment(html);
        doc.outputSettings().prettyPrint(false);
        Element body = doc.body();

        // 1. 危险元素整段删除
        body.select(DROP_SELECTOR).remove();

        // 2. 非白名单标签解包（保留文字内容，例如 <font>、<center>）
        //    注意 body 自身也会出现在 select("*") 里，解包 body 会把结果清空
        for (Element el : new ArrayList<>(body.select("*"))) {
            if (el == body) {
                continue;
            }
            if (!ALLOWED_TAGS.contains(el.tagName().toLowerCase(Locale.ROOT))) {
                el.unwrap();
            }
        }

        // 3. 属性过滤：只留白名单，去掉所有 on* 事件与危险协议
        for (Element el : new ArrayList<>(body.select("*"))) {
            if (el == body) {
                continue;
            }
            for (Attribute attr : new ArrayList<>(el.attributes().asList())) {
                String key = attr.getKey().toLowerCase(Locale.ROOT);
                if (!ALLOWED_ATTRS.contains(key) || key.startsWith("on")) {
                    el.removeAttr(attr.getKey());
                }
            }
            cleanUrl(el, "href");
            cleanUrl(el, "src");
            if (el.hasAttr("style") && !isSafeStyle(el.attr("style"))) {
                el.removeAttr("style");
            }
            if (el.hasAttr("srcset")) {
                el.removeAttr("srcset");
            }
            if ("a".equals(el.tagName()) && "_blank".equals(el.attr("target"))
                    && !el.attr("rel").contains("noopener")) {
                el.attr("rel", "noopener noreferrer");
            }
        }

        // 4. 去掉 img 上残留的 data: 以外的内联脚本载体（后备）
        for (Element img : body.select("img")) {
            if (!img.hasAttr("src") || img.attr("src").isBlank()) {
                img.remove();
            }
        }
        return body.html();
    }

    private static void cleanUrl(Element el, String attr) {
        if (!el.hasAttr(attr)) {
            return;
        }
        String raw = el.attr(attr).trim();
        // 去掉控制字符与空白，防止 "java\nscript:" 这类绕过
        String normalized = raw.replaceAll("[\\u0000-\\u0020]", "").toLowerCase(Locale.ROOT);
        if (normalized.startsWith("javascript:")
                || normalized.startsWith("vbscript:")
                || normalized.startsWith("data:text/html")
                || normalized.startsWith("data:application")
                || normalized.startsWith("file:")) {
            el.removeAttr(attr);
            return;
        }
        if ("href".equals(attr) && normalized.startsWith("data:")) {
            el.removeAttr(attr);
        }
    }

    private static boolean isSafeStyle(String style) {
        String s = style.toLowerCase(Locale.ROOT).replaceAll("[\\u0000-\\u0020]", "");
        return !s.contains("expression(")
                && !s.contains("javascript:")
                && !s.contains("behavior:")
                && !s.contains("url(");
    }

    /** 供测试用：返回被允许的标签名（只读）。 */
    public static List<String> allowedTags() {
        return List.copyOf(ALLOWED_TAGS);
    }
}
