/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.common;

import org.springframework.stereotype.Component;

import java.util.Locale;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import lombok.extern.slf4j.Slf4j;
import oss.fosslight.CoTopComponent;

@Component("CommentHtmlSanitizer")
@Slf4j
public class CommentHtmlSanitizer extends CoTopComponent {
	// Allow Summernote and CKEditor formatting tags/attributes while blocking scripts and event handlers
    private static final Safelist COMMENT_SAFELIST = new Safelist()
												            .addTags(
												                    "p", "div", "span", "br", "hr", "pre", "code", "blockquote",
												                    "h1", "h2", "h3", "h4", "h5", "h6",
												                    "ul", "ol", "li", "dl", "dt", "dd",
												                    "figure", "figcaption", "address", "section", "article", "header", "footer", "aside"
												            )
												            .addTags(
												                    "a", "b", "strong", "i", "em", "u", "s", "strike", "del", "ins",
												                    "sub", "sup", "small", "mark", "abbr", "cite", "q", "kbd", "samp", "var", "time", "bdi", "bdo"
												            )
												            .addTags("table", "caption", "colgroup", "col", "thead", "tbody", "tfoot", "tr", "th", "td")
												            .addTags("img")
												            .addAttributes(":all", "class", "style", "title", "dir", "lang", "id")
												            .addAttributes("a", "href", "target", "rel", "name", "download", "type")
												            .addProtocols("a", "href", "http", "https", "mailto", "tel")
												            .addAttributes("img", "src", "alt", "width", "height", "loading", "decoding")
												            .addProtocols("img", "src", "http", "https")
												            .addAttributes("table", "border", "cellpadding", "cellspacing", "summary", "width", "align")
												            .addAttributes("col", "span", "width")
												            .addAttributes("colgroup", "span", "width")
												            .addAttributes("th", "colspan", "rowspan", "scope", "headers", "abbr", "width", "align", "valign")
												            .addAttributes("td", "colspan", "rowspan", "headers", "width", "align", "valign")
												            .addAttributes("tr", "align", "valign")
												            .addAttributes("figure", "class")
												            .addAttributes("blockquote", "cite")
												            .addAttributes("q", "cite")
												            .addAttributes("time", "datetime")
												            .addAttributes("abbr", "title");

    public String sanitize(String rawHtml) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return "";
        }

        String cleaned = Jsoup.clean(rawHtml, COMMENT_SAFELIST);
        Document doc = Jsoup.parseBodyFragment(cleaned);

        // Enforce safe URLs and harden target="_blank" links against tabnabbing
        for (Element link : doc.select("a[href]")) {
            String href = link.attr("href").trim();
            if (!isSafeCommentUrl(href)) {
                link.removeAttr("href");
            }
            if ("_blank".equalsIgnoreCase(link.attr("target").trim())) {
                link.attr("rel", "noopener noreferrer");
            }
        }

        for (Element image : doc.select("img[src]")) {
            String src = image.attr("src").trim();
            if (!isSafeImageUrl(src)) {
                image.removeAttr("src");
            }
        }

        // Remove dangerous CSS constructs inside inline style attributes
        for (Element el : doc.select("[style]")) {
            if (containsUnsafeCss(el.attr("style"))) {
                el.removeAttr("style");
            }
        }

        return doc.body().html();
    }

    private boolean isSafeCommentUrl(String href) {
        String lower = href.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:") || lower.startsWith("tel:") || (lower.startsWith("/") && !lower.startsWith("//")) || lower.startsWith("#");
    }

    private boolean isSafeImageUrl(String src) {
        String lower = src.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") || (lower.startsWith("/") && !lower.startsWith("//"));
    }

    private boolean containsUnsafeCss(String style) {
        if (style == null || style.isBlank()) {
            return false;
        }
        String lower = style.toLowerCase(Locale.ROOT);
        return lower.contains("expression(") || lower.contains("javascript:") || lower.contains("vbscript:") || lower.contains("behavior:") || lower.contains("-moz-binding") || lower.contains("url(");
    }
}
