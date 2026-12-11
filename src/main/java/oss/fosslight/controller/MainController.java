/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.controller;

import java.io.IOException;
import java.io.PrintWriter;
import java.security.Principal;
import java.util.Map;
import java.util.regex.Pattern;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import oss.fosslight.common.CoConstDef;
import oss.fosslight.common.CommonFunction;
import oss.fosslight.common.Url;
import oss.fosslight.common.Url.MAIN;

@Controller
public class MainController{
	private static final Pattern SAFE_PATH_SEGMENT_PATTERN = Pattern.compile("^[A-Za-z0-9_-]+$");
	private static final Pattern SAFE_COMPONENT_TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]+$");
	
	@GetMapping(value={MAIN.INDEX_EMPTY, MAIN.INDEX})
	public String index(HttpServletRequest req, HttpServletResponse res, Model model, Principal principal, HttpSession session) {
		model.addAttribute("dashboardFlag", CommonFunction.propertyFlagCheck("menu.dashboard.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("statisticsFlag", CommonFunction.propertyFlagCheck("menu.statistics.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("projectFlag", CommonFunction.propertyFlagCheck("menu.project.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("partnerFlag", CommonFunction.propertyFlagCheck("menu.partner.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("batFlag", CommonFunction.propertyFlagCheck("menu.bat.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("binarydbFlag", CommonFunction.propertyFlagCheck("menu.binarydb.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("complianceStatusFlag", CommonFunction.propertyFlagCheck("menu.compliancestatus.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("externalLinkFlag", CommonFunction.propertyFlagCheck("menu.externallink.use.flag", CoConstDef.FLAG_YES));
		model.addAttribute("checkFlag", CommonFunction.propertyFlagCheck("checkFlag", CoConstDef.FLAG_YES));
		return "main/index";
	}
	
	@RequestMapping(value= { CoConstDef.HEALTH_CHECK_URL }, produces=MediaType.TEXT_HTML_VALUE)
	public void healthCheck( HttpServletRequest req, HttpServletResponse res ) throws IOException {
		String ip = req.getHeader("X-FORWARDED-FOR");
		
		if (ip == null) {
			ip = req.getRemoteAddr();
		}
		
		PrintWriter pw = res.getWriter();
		pw.write(" - Client IP : " + ip);
		pw.close();
	}

	@PostMapping(value = Url.RENDER.COMPONENT)
	public String showPromptPopup(Model model, @RequestBody Map<String, Object> param) {
//		String category = (String) param.get("category");
//		String templateName = (String) param.get("templateName");
//		String fragmentName = (String) param.get("fragmentName");
//
//		if (param.containsKey("data")) {
//			model.addAttribute("data", param.get("data"));
//		}
//
//		String v = String.format("%s/%s :: %s", category, templateName ,fragmentName);
//		return String.format("%s/%s :: %s", category, templateName ,fragmentName);
		
		// Allow only alphanumeric characters, hyphens, and underscores in view/fragment tokens
		Map<String, Object> safeParam = (param != null) ? param : java.util.Collections.emptyMap();
		
		String category = extractSafeCategoryPath(safeParam, "category", "common");
	    String templateName = extractSafeComponentToken(safeParam, "templateName", "empty");
	    String fragmentName = extractOptionalSafeComponentToken(safeParam, "fragmentName");

	    if (param != null && param.containsKey("data")) {
	        model.addAttribute("data", param.get("data"));
	    }

	    if (fragmentName != null && !fragmentName.isEmpty()) {
			return String.format("%s/%s :: %s", category, templateName, fragmentName);
		}
		return String.format("%s/%s", category, templateName);
	}
	
	private String extractSafeCategoryPath(Map<String, Object> param, String key, String defaultValue) {
	    Object rawValue = param.get(key);
	    if (!(rawValue instanceof String)) {
	        return defaultValue;
	    }

	    String value = ((String) rawValue).trim();
	    if (value.isEmpty() || value.contains("..") || value.contains("\\")) {
	        return defaultValue;
	    }

	    String normalized = value.replaceAll("^/+|/+$", "");
	    if (normalized.isEmpty()) {
	        return defaultValue;
	    }

	    String[] segments = normalized.split("/");
	    for (String segment : segments) {
	        String trimmedSegment = segment.trim();
	        if (trimmedSegment.isEmpty() || ".".equals(trimmedSegment) || "..".equals(trimmedSegment)) {
	            return defaultValue;
	        }
	        if (!SAFE_PATH_SEGMENT_PATTERN.matcher(trimmedSegment).matches()) {
	            return defaultValue;
	        }
	    }

	    return String.join("/", segments);
	}
	
	private String extractSafeComponentToken(Map<String, Object> param, String key, String defaultValue) {
	    Object rawValue = param.get(key);
	    if (!(rawValue instanceof String)) {
	        return defaultValue;
	    }

	    String value = ((String) rawValue).trim();
	    if (value.isEmpty() || value.contains("..") || value.contains("/") || value.contains("\\")) {
	        return defaultValue;
	    }

	    if (!SAFE_COMPONENT_TOKEN_PATTERN.matcher(value).matches()) {
	        return defaultValue;
	    }

	    return value;
	}

	private String extractOptionalSafeComponentToken(Map<String, Object> param, String key) {
	    Object rawValue = param.get(key);
	    if (!(rawValue instanceof String)) {
	        return null;
	    }

	    String value = ((String) rawValue).trim();
	    if (value.isEmpty() || value.contains("..") || value.contains("/") || value.contains("\\")) {
	        return null;
	    }

	    if (!SAFE_COMPONENT_TOKEN_PATTERN.matcher(value).matches()) {
	        return null;
	    }

	    return value;
	}
}
