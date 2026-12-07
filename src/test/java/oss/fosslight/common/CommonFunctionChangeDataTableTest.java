/*
 * Copyright (c) 2026 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import oss.fosslight.CoTopComponent;

class CommonFunctionChangeDataTableTest {
	private static final String TOGGLE_PLACEHOLDER = "{{msg.common.change.details.toggle}}";
	private MessageSource originalMessageSource;
	private LocaleContext originalLocaleContext;
	private ResourceBundleMessageSource messages;

	@BeforeEach
	void setUpMessages() {
		originalMessageSource = (MessageSource) ReflectionTestUtils.getField(CoTopComponent.class, "messageSource");
		originalLocaleContext = LocaleContextHolder.getLocaleContext();
		messages = new ResourceBundleMessageSource();
		messages.setBasename("messages/message");
		messages.setDefaultEncoding("UTF-8");
		ReflectionTestUtils.setField(CoTopComponent.class, "messageSource", messages);
		LocaleContextHolder.setLocale(Locale.ENGLISH);
	}

	@AfterEach
	void restoreMessages() {
		ReflectionTestUtils.setField(CoTopComponent.class, "messageSource", originalMessageSource);
		LocaleContextHolder.setLocaleContext(originalLocaleContext);
	}

	@ParameterizedTest
	@ValueSource(strings = {"oss", "nick"})
	void collapsesTwoColumnChangesWithoutHidingMessage(String target) {
		Document document = Jsoup.parseBodyFragment(CommonFunction.changeDataToTableFormat(
				target, "Name changed.", List.of(" old name | new name ", "old alias|new alias")));

		Element details = document.selectFirst("details");
		assertThat(details).isNotNull();
		assertThat(details.hasAttr("open")).isFalse();
		assertThat(details.child(0).tagName()).isEqualTo("summary");
		assertThat(details.selectFirst("summary").text()).isEqualTo(TOGGLE_PLACEHOLDER);
		assertThat(document.selectFirst("body > p > b").text()).isEqualTo("Name changed.");
		assertThat(details.select("p")).isEmpty();
		assertThat(details.select("th").eachText()).containsExactly("Before", "After");
		assertThat(details.select("tbody tr")).hasSize(2);
		assertThat(details.select("td").eachText()).containsExactly("old name", "new name", "old alias", "new alias");
	}

	@Test
	void preservesLicenseLinksAndHighlightsInsideCollapsedTable() {
		String ossLink = "<a href=\"/oss/1\">example (1.0)</a>";
		String before = "Apache-2.0,<span style=\"background-color:yellow;\">EPL-1.0</span>";
		Document document = Jsoup.parseBodyFragment(CommonFunction.changeDataToTableFormat(
				"license", "License Name changed.", List.of(ossLink + "|" + before + "|Apache-2.0")));

		Element details = document.selectFirst("details");
		assertThat(details.hasAttr("open")).isFalse();
		assertThat(details.select("th").eachText()).containsExactly("OSS", "Before", "After");
		assertThat(details.select("td").eachText())
				.containsExactly("example (1.0)", "Apache-2.0,EPL-1.0", "Apache-2.0");
		assertThat(details.selectFirst("a").attr("href")).isEqualTo("/oss/1");
		assertThat(details.selectFirst("span").attr("style")).isEqualTo("background-color:yellow;");
	}

	@Test
	void keepsSectionLabelsVisibleAndTablesIndependentlyCollapsed() {
		String oss = CommonFunction.changeDataToTableFormat("oss", "", List.of("old|new"));
		String license = CommonFunction.changeDataToTableFormat("license", "", List.of("example|MIT|Apache-2.0"));
		Document document = Jsoup.parseBodyFragment(oss + "<br>" + license);

		assertThat(document.select(".custom-layout > b").eachText()).containsExactly("Open Source", "License");
		assertThat(document.select(".custom-layout > details")).hasSize(2);
		assertThat(document.select("details[open], details details")).isEmpty();
		assertThat(document.select("details > table")).hasSize(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"ko", "en"})
	void usesLocalizedSummary(String language) {
		Locale locale = Locale.forLanguageTag(language);
		LocaleContextHolder.setLocale(locale);
		String placeholderComment = CommonFunction.changeDataToTableFormat("nick", "", List.of("old|new"));
		String localizedComment = CommonFunction.resolveCommentI18nPlaceholder(placeholderComment);
		Document document = Jsoup.parseBodyFragment(localizedComment);

		assertThat(document.selectFirst("summary").text())
				.isEqualTo(messages.getMessage("msg.common.change.details.toggle", null, locale));
		assertThat(document.select(".custom-layout > b")).isEmpty();
	}

	@Test
	void keepsPlaceholderWhenMessageKeyMissing() {
		ResourceBundleMessageSource noMessageSource = new ResourceBundleMessageSource();
		noMessageSource.setBasename("messages/not-found");
		ReflectionTestUtils.setField(CoTopComponent.class, "messageSource", noMessageSource);

		String placeholderComment = CommonFunction.changeDataToTableFormat("nick", "", List.of("old|new"));
		String unresolved = CommonFunction.resolveCommentI18nPlaceholder(placeholderComment);
		Document document = Jsoup.parseBodyFragment(unresolved);

		assertThat(document.selectFirst("summary").text()).isEqualTo(TOGGLE_PLACEHOLDER);
	}
}
