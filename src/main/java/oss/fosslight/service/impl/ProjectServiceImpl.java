/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.service.impl;

import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.annotation.PostConstruct;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.reflect.TypeToken;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.HtmlUtils;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import lombok.extern.slf4j.Slf4j;
import oss.fosslight.CoTopComponent;
import oss.fosslight.api.advice.CProjectNotFoundException;
import oss.fosslight.api.advice.CSupplementNoticeGenerationException;
import oss.fosslight.util.OssComponentUtil;
import oss.fosslight.common.CoCodeManager;
import oss.fosslight.common.CoConstDef;
import oss.fosslight.common.CommonFunction;
import oss.fosslight.domain.*;
import oss.fosslight.repository.CodeMapper;
import oss.fosslight.repository.PartnerMapper;
import oss.fosslight.repository.ProjectMapper;
import oss.fosslight.repository.T2UserMapper;
import oss.fosslight.service.CommentService;
import oss.fosslight.service.FileService;
import oss.fosslight.service.HistoryService;
import oss.fosslight.service.OssService;
import oss.fosslight.service.OsvDataService;
import oss.fosslight.service.PartnerService;
import oss.fosslight.service.ProjectService;
import oss.fosslight.service.T2UserService;
import oss.fosslight.service.VerificationService;
import oss.fosslight.util.DateUtil;
import oss.fosslight.util.ExcelDownLoadUtil;
import oss.fosslight.util.FileUtil;
import oss.fosslight.util.StringUtil;
import oss.fosslight.validation.T2CoValidationConfig;
import oss.fosslight.validation.T2CoValidationResult;
import oss.fosslight.validation.custom.T2CoProjectValidator;

@Service
@Slf4j
public class ProjectServiceImpl extends CoTopComponent implements ProjectService{
	// Service
	@Autowired private OssService ossService;
	@Autowired private VerificationService verificationService;
	@Autowired private FileService fileService;
	@Autowired private CommentService commentService;
	@Autowired private T2UserService t2UserService;
	@Autowired private PartnerService partnerService;
	@Autowired private ProjectService projectService;
	@Autowired private HistoryService historyService;
	@Autowired private OsvDataService osvDataService;
	
	// Mapper
	@Autowired private ProjectMapper projectMapper;
	@Autowired private T2UserMapper userMapper;
	@Autowired private PartnerMapper partnerMapper;
	@Autowired private CodeMapper codeMapper;

	@Autowired Environment env;
	
	private String JDBC_DRIVER;
	private String DB_URL;
	private String USERNAME;
	private String PASSWORD;
	
	@Autowired private SqlSessionFactory sqlSessionFactory;
	
	@Value("${fl.scan.service.url:}") private String flScanServiceUrl;
	private final RestTemplate internalApiRestTemplate;
	
	public ProjectServiceImpl(@Qualifier("internalApiRestTemplate") RestTemplate internalApiRestTemplate) {
        this.internalApiRestTemplate = internalApiRestTemplate;
    }
	
	@PostConstruct
	public void setResourcePathPrefix(){
		JDBC_DRIVER = env.getRequiredProperty("spring.datasource.driver-class-name");
		DB_URL = env.getRequiredProperty("spring.datasource.url");
		if (!DB_URL.startsWith("jdbc:mariadb")) DB_URL = "jdbc:mariadb://" + DB_URL;
		USERNAME = env.getRequiredProperty("spring.datasource.username");
		PASSWORD = env.getRequiredProperty("spring.datasource.password");
	}
	
	@Override
	@Cacheable(value="autocompleteProjectCache", key="{#root.methodName}")
	public List<Map<String, String>> getProjectNameList(Project project) {
		List<Project> prjNameList = projectMapper.getProjectNameList(project);
		List<Map<String, String>> prjNameMapList = prjNameList.stream().map(e -> {
														Map<String, String> map = new HashMap<>();
														map.put("prjName", e.getPrjName());
														return map;
													}).collect(Collectors.toList());
		return prjNameMapList;
	}
	
	@Override
	@Cacheable(value="autocompleteProjectCache", key="{#root.methodName, #project?.creator, #project?.identificationStatus}")
	public List<Project> getProjectIdList(Project project) {
		return projectMapper.getProjectIdList(project);
	}
	
	@Override
	@Cacheable(value="autocompleteProjectCache", key="{#root.methodName, #project?.creator}")
	public List<Project> getProjectModelNameList() {
		return projectMapper.getProjectModelNameList();
	}
	
	@Override
	public String getReviewerList(String adminYn) {
		String ldapFlag = CoCodeManager.getCodeExpString(CoConstDef.CD_SYSTEM_SETTING, CoConstDef.CD_LDAP_USED_FLAG);
		List<T2Users> userList = userMapper.selectReviwer(ldapFlag);
		StringBuilder sb = new StringBuilder();
		sb.append( " : " +  ";");
		
		for (T2Users user : userList) {
			user.getUserId();
			sb.append(user.getUserId() + ":" + user.getUserName() + ";");
		}
		
		return sb.toString();
	}
	
	@Override
	public String getAdminUserList() {
		List<T2Users> userList = userMapper.selectAdminUser();
		StringBuilder sb = new StringBuilder();
		sb.append( " : " +  ";");
		
		for (T2Users user : userList) {
			user.getUserId();
			sb.append(user.getUserId() + ":" + user.getUserName() + ";");
		}
		
		return sb.toString();
	}
	
	
	@Override
	public Map<String, Object> getProjectList(Project project) {
		HashMap<String, Object> map = new HashMap<>();
		List<Project> list = null;
		String standardScore = CoCodeManager.getCodeExpString(CoConstDef.CD_VULNERABILITY_MAILING_SCORE, CoConstDef.CD_VULNERABILITY_MAILING_SCORE_STANDARD);
		
		try {
			// OSS NAME으로 검색하는 경우 NICK NAME을 포함하도록 추가
			if (!isEmpty(project.getOssName()) && CoCodeManager.OSS_INFO_UPPER_NAMES.containsKey(project.getOssName().toUpperCase())) {
				String[] nickNames = ossService.getOssNickNameListByOssName(project.getOssName());
				
				if (nickNames != null && nickNames.length > 0) {
					project.setOssNickNames(nickNames);
				}
			}
			
			int records = projectMapper.selectProjectTotalCount(project);
			project.setTotListSize(records);
			String ossId = project.getOssId();

			if (!StringUtil.isEmpty(ossId)) {
				list = projectMapper.selectUnlimitedOssComponentBomList(project);
			} else {
				if (CommonFunction.propertyFlagCheck("menu.bat.use.flag", CoConstDef.FLAG_NO)) {
					project.setIdentificationSubStatusBat(CoConstDef.FLAG_NO);
				}
				
				list = projectMapper.selectProjectList(project);
				
				if (list != null) {
					boolean isNumberic = false;
					if (!isEmpty(project.getPrjIdName())) {
						isNumberic = project.getPrjIdName().chars().allMatch(Character::isDigit);
					}
					if (isNumberic) {
						List<Project> filteredList = list.stream().filter(e -> e.getPrjId().equalsIgnoreCase(project.getPrjName())).collect(Collectors.toList());
						if (filteredList != null && !filteredList.isEmpty()) {
							List<Project> sortedList = new ArrayList<>();
							sortedList.addAll(filteredList);
							sortedList.addAll(list.stream().filter(e -> !e.getPrjId().equalsIgnoreCase(project.getPrjName())).collect(Collectors.toList()));
							list = sortedList;
						}
					}
					
					ProjectIdentification identification = new ProjectIdentification();
					identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
					identification.setMerge(CoConstDef.FLAG_NO);
					
					// 코드변환처리
					list.forEach(bean -> {
						bean.setStandardScore(Float.valueOf(standardScore));
						// DISTRIBUTION Android Flag
						String androidFlag = CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equalsIgnoreCase(avoidNull(bean.getNoticeType())) ? CoConstDef.FLAG_YES : CoConstDef.FLAG_NO;
						bean.setAndroidFlag(androidFlag);
						
						if (CoConstDef.FLAG_YES.equals(androidFlag)) {
							bean.setNoticeTypeEtc(CommonFunction.tabTitleSubStr(CoConstDef.CD_PLATFORM_GENERATED, bean.getNoticeTypeEtc()));
						}
						
						// DISTRIBUTION_TYPE
						bean.setDistributionType(CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTION_TYPE, bean.getDistributionType()));
						// Project Status
						bean.setStatus(CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_STATUS, bean.getStatus()));
						// Project priority 
						bean.setPriority(CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_PRIORITY, bean.getPriority()));
						// Identification Status
						bean.setIdentificationStatus(CoCodeManager.getCodeString(CoConstDef.CD_IDENTIFICATION_STATUS, bean.getIdentificationStatus()));
						// Verification Status
						bean.setVerificationStatus(CoCodeManager.getCodeString(CoConstDef.CD_IDENTIFICATION_STATUS, bean.getVerificationStatus()));
						// Distribute Status
						String distributionStatus = CoConstDef.CD_DTL_DISTRIBUTE_STATUS_PROCESS.equals(bean.getDistributionStatus()) ? CoConstDef.CD_DTL_DISTRIBUTE_STATUS_PROGRESS : bean.getDistributionStatus();
						bean.setDistributionStatus(CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTE_STATUS, distributionStatus));
						// DIVISION
						bean.setDivision(CoCodeManager.getCodeString(CoConstDef.CD_USER_DIVISION, bean.getDivision()));
						
						List<String> permissionCheckList = CommonFunction.checkUserPermissions("", new String[] {bean.getPrjId()}, "project");
						if (CollectionUtils.isNotEmpty(permissionCheckList)) {
							boolean isPermission = false;
							for (String userId : permissionCheckList) {
								if (userId.equalsIgnoreCase(loginUserName())) {
									isPermission = true;
									break;
								}
							}
							if (bean.getPublicYn().equals(CoConstDef.FLAG_NO) && !CommonFunction.isAdmin() && !isPermission) {
								bean.setPermission(0);
								bean.setStatusPermission(0);
							} else {
								if (!CommonFunction.isAdmin() && !isPermission) {
									bean.setStatusPermission(0);
								} else {
									bean.setStatusPermission(1);
								}
								bean.setPermission(1);
							}
						}
						
						if (!CoConstDef.FLAG_YES.equals(androidFlag)) {
							bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
						} else {
							bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID);
						}
					});
				}
			}

			map.put("page", project.getCurPage());
			map.put("total", project.getTotBlockSize());
			map.put("records", records);
			map.put("rows", list);
		} catch (Exception e) {
			log.error(e.getMessage());
		}

		return map;
	}
	
	private Project checkIfVulnerabilityResolutionIsFixed(Project bean) {
		Project project = new Project();
		project.setPrjId(bean.getPrjId());
		
		String fixedCvssScore = "";
		String notFixedCvssScore = "";
		int fixedCheckCnt = 0;
//		Map<String, Object> result = getSecurityGridList(bean, true);
//		List<OssComponents> securityList = (List<OssComponents>) result.get("fullDiscoveredList");
		
		Map<String, Object> securityGridMap = new HashMap<>();
		ProjectIdentification identification = new ProjectIdentification();
		identification.setReferenceId(bean.getPrjId());
		
		Project prjInfo = projectMapper.selectProjectMaster2(project.getPrjId());
		if (!prjInfo.getNoticeType().equals(CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED)) {
			identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
		} else {
			identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
		}
		identification.setSkipVulnerabilityResolution(CoConstDef.FLAG_YES);
		
		List<Vulnerability> securityList = projectMapper.selectSecurityListForProject(identification);
		List<OssComponents> securityDatalist = projectMapper.getSecurityDataList(identification);
		
		int securityIdx = 1;
		if (CollectionUtils.isNotEmpty(securityList)) {
			securityIdx += securityList.size();
		}
		
		if (CollectionUtils.isNotEmpty(securityDatalist)) {
			for (OssComponents oss : securityDatalist) {
				String key = "";
				if (!isEmpty(oss.getOssVersion())) {
					key = (oss.getOssName() + "_" + oss.getOssVersion() + "_" + oss.getCveId() + "_" + oss.getCvssScore()).toUpperCase();
				} else {
					key = (oss.getOssName() + "_" + avoidNull(oss.getOssVersion()) + "_" + oss.getCvssScore()).toUpperCase();
				}
				securityGridMap.put(key, oss);
			}
		}
		
		List<OssComponents> osvDataList = osvDataService.getSecurityVulnerabilityList(securityGridMap, identification, bean.getPrjId(), securityIdx, true);
		List<Vulnerability> osvSecurityDataList = null;
		if (CollectionUtils.isNotEmpty(osvDataList)) {
			osvSecurityDataList = CollectionUtils.isEmpty(osvDataList) ? new ArrayList<>() :
								    osvDataList.stream()
								        .map(osvData -> {
								            Vulnerability vuln = new Vulnerability();
								            vuln.setOssName(osvData.getOssName());
								            vuln.setOssVersion(osvData.getOssVersion());
								            vuln.setCveId(osvData.getCveId());
								            vuln.setCvssScore(osvData.getCvssScore());
								            vuln.setVulnerabilityResolution(osvData.getVulnerabilityResolution());
								            vuln.setGroupKeyId(osvData.getGroupKeyId());
								            return vuln;
								        })
								        .collect(Collectors.toList());
		}
		if (osvSecurityDataList != null) {
			if (CollectionUtils.isNotEmpty(securityList)) {
				Set<String> existingKeys = new HashSet<>();
				for (Vulnerability item : securityList) {
					item.setGroupKeyId(item.getCveId());
				    String uniqueKey = generateKey(item.getOssName(), item.getOssVersion(), item.getCveId(), null);
				    existingKeys.add(uniqueKey);
				}
				for (Vulnerability item : osvSecurityDataList) {
					String uniqueKey = generateKey(item.getOssName(), item.getOssVersion(), item.getCveId(), null);
					if (existingKeys.add(uniqueKey)) {
						securityList.add(item);
					}
				}
				securityList.sort(Comparator
						.comparing(Vulnerability::getOssName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
						.thenComparing(Vulnerability::getOssVersion, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
						.thenComparing(Vulnerability::getGroupKeyId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
						.thenComparing(item -> {
					        String cveId = item.getCveId();
					        String groupKeyId = item.getGroupKeyId();
					        return (!isEmpty(cveId) && !isEmpty(groupKeyId) && cveId.trim().equalsIgnoreCase(groupKeyId.trim())) ? 0 : 1;
						})
						.thenComparing(Vulnerability::getCveId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
					);
			} else {
				securityList = new ArrayList<>();
				securityList.addAll(osvSecurityDataList);
			}
		}
		
		OssComponents ossComponents = null;
		for (Vulnerability pi : securityList) {
			boolean hasEmpty = isEmpty(pi.getOssVersion()) ? true : false;
			String key = (pi.getOssName() + "_" + pi.getOssVersion() + "_" + pi.getCveId() + "_" + pi.getCvssScore()).toUpperCase();
			if (!hasEmpty) {
				ossComponents = (OssComponents) securityGridMap.get(key);
				if (ossComponents != null) {
					pi.setVulnerabilityResolution(ossComponents.getVulnerabilityResolution());
				}
				ossComponents = null;
			}
		}
		
		if (CollectionUtils.isNotEmpty(securityList)) {
			int emptyVersionCnt = securityList.stream().filter(e -> isEmpty(e.getOssVersion())).collect(Collectors.toList()).size();
			int invalidScoreCnt = securityList.stream().filter(e -> !isEmpty(e.getOssVersion()) && !CommonFunction.isBigDecimal(e.getCvssScore())).collect(Collectors.toList()).size();;
			int securityListCnt = securityList.stream().filter(e -> !isEmpty(e.getOssVersion()) && CommonFunction.isBigDecimal(e.getCvssScore()) && Float.valueOf(e.getCvssScore()) >= bean.getStandardScore()).collect(Collectors.toList()).size();
			
			for (Vulnerability oc : securityList) {
				if (!CommonFunction.isBigDecimal(oc.getCvssScore())) {
					continue;
				}
				if (avoidNull(oc.getVulnerabilityResolution()).equalsIgnoreCase("Fixed")) {
					fixedCheckCnt++;
					continue;
				} else {
					if (!isEmpty(notFixedCvssScore) && !isEmpty(oc.getCvssScore())) {
						if (new BigDecimal(oc.getCvssScore()).compareTo(new BigDecimal(notFixedCvssScore)) > 0) {
							notFixedCvssScore = oc.getCvssScore();
						}
					} else {
						if (!isEmpty(oc.getCvssScore())) {
							notFixedCvssScore = oc.getCvssScore();
						}
					}
				}
				
				if (!avoidNull(oc.getVulnerabilityResolution()).equalsIgnoreCase("Fixed")) {
					if (isEmpty(fixedCvssScore) && !isEmpty(oc.getCvssScore())) {
						fixedCvssScore = oc.getCvssScore();
					} else {
						if (!isEmpty(fixedCvssScore) && !isEmpty(oc.getCvssScore())) {
							if (new BigDecimal(oc.getCvssScore()).compareTo(new BigDecimal(fixedCvssScore)) > 0) {
								fixedCvssScore = oc.getCvssScore();
							}
						}
					}
				}
			}
			
			if (emptyVersionCnt == (securityList.size() - invalidScoreCnt)) {
				project.setSecCode("notFixed");
				project.setCvssScore(notFixedCvssScore);
			} else {
				if (fixedCheckCnt > 0 && fixedCheckCnt == (securityListCnt - invalidScoreCnt)) {
					project.setSecCode("Fixed");
					project.setCvssScore(fixedCvssScore);
				} else {
					project.setSecCode("notFixed");
					project.setCvssScore(notFixedCvssScore);
				}
			}
		} else {
			
		}
		
		project.setCvssScore(avoidNull(project.getCvssScore(), CoConstDef.FLAG_NO));
		project.setSecCode(avoidNull(project.getSecCode(), CoConstDef.FLAG_NO));
		
		return project;
	}

	@Override
	public Project getProjectDetail(Project project) {
		String standardScore = CoCodeManager.getCodeExpString(CoConstDef.CD_VULNERABILITY_MAILING_SCORE, CoConstDef.CD_VULNERABILITY_MAILING_SCORE_STANDARD);
		// master
		project = projectMapper.selectProjectMaster(project.getPrjId());
		if (project == null) {
			return null;
		}
		
		// 이전에 생성된 프로젝트를 위해 Default를 설정한다.
		Map<String, Object> NoticeInfo = projectMapper.getNoticeType(project.getPrjId());
		if (NoticeInfo == null) {
			NoticeInfo = new HashMap<>();
		}
		project.setNoticeType(avoidNull((String) NoticeInfo.get("noticeType"), CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL));
		project.setNoticeTypeEtc(avoidNull((String) NoticeInfo.get("noticeTypeEtc")));
		project.setAndroidFlag(CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(avoidNull(project.getNoticeType())) ? CoConstDef.FLAG_YES : CoConstDef.FLAG_NO);
		// watcher
		List<Project> watcherList = projectMapper.selectWatchersList(project);
		if (!CollectionUtils.isEmpty(watcherList)) {
			T2Users param = new T2Users();
			for (Project wat : watcherList) {
				if (!isEmpty(wat.getPrjUserId())) {
					param.setUserId(wat.getPrjUserId());
					T2Users userInfo = userMapper.getUser(param);
					if (userInfo != null) {
						wat.setPrjDivision(userInfo.getDivision());
						wat.setPrjUserName(userInfo.getUserName());
						String codeNm = CoCodeManager.getCodeString(CoConstDef.CD_USER_DIVISION, userInfo.getDivision());
						if (!isEmpty(codeNm)) {
							wat.setPrjDivisionName(codeNm);
						} else {
							wat.setPrjDivisionName(null);
						}
					}
				}
			}
			project.setWatcherList(watcherList);
		}

		// file
		if (!isEmpty(project.getSrcCsvFileId())) {
			project.setCsvFile(projectMapper.selectCsvFile(project.getPrjId(), CoConstDef.CD_DTL_COMPONENT_ID_SRC, project.getSrcCsvFileId()));
		}
		
		if (!isEmpty(project.getDepCsvFileId())) {
			project.setDepCsvFile(projectMapper.selectCsvFile(project.getPrjId(), CoConstDef.CD_DTL_COMPONENT_ID_DEP, project.getDepCsvFileId()));
		}
		
		if (!isEmpty(project.getBinCsvFileId())) {
			project.setBinCsvFile(projectMapper.selectCsvFile(project.getPrjId(), CoConstDef.CD_DTL_COMPONENT_ID_BIN, project.getBinCsvFileId()));
		}
		
		if (!isEmpty(project.getBinBinaryFileId())) {
			project.setBinBinaryFile(projectMapper.selectFileInfoById(project.getBinBinaryFileId()));
		}
		
		project.setAndroidCsvFile(projectMapper.selectAndroidCsvFile(project));
		project.setAndroidNoticeFile(projectMapper.selectAndroidNoticeFile(project));
		
		if (!isEmpty(project.getSrcAndroidResultFileId())) {
			project.setAndroidResultFile(projectMapper.selectAndroidResultFile(project));
		}
		
		if (!isEmpty(project.getScrtCsvFileId())) {
			project.setScrtCsvFile(projectMapper.selectCsvFile(project.getPrjId(), null, project.getScrtCsvFileId()));
		}
		
		//  button(삭제/복사/저장) view 여부
		if (CommonFunction.isAdmin()) {
			project.setViewOnlyFlag(CoConstDef.FLAG_NO);
		} else {
			project.setViewOnlyFlag(projectMapper.selectViewOnlyFlag(project));
		}
		
		int resultCnt = projectMapper.getOssAnalysisDataCnt(project);
		
		if (resultCnt > 0) {
			Project analysisStatus = projectMapper.getOssAnalysisData(project);
			project.setAnalysisStartDate(analysisStatus.getAnalysisStartDate());
			project.setOssAnalysisStatus(analysisStatus.getOssAnalysisStatus());
		}
		
		project.setStandardScore(Float.valueOf(standardScore));
		if (project.getAndroidFlag().equals(CoConstDef.FLAG_YES)) {
			project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID);
		} else {
			project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
		}
		
		List<String> permissionCheckList = CommonFunction.checkUserPermissions("", new String[] {project.getPrjId()}, "project");
		if (CollectionUtils.isNotEmpty(permissionCheckList)) {
			boolean isPermission = false;
			for (String userId : permissionCheckList) {
				if (userId.equalsIgnoreCase(loginUserName())) {
					isPermission = true;
					break;
				}
			}
			if (avoidNull(project.getPublicYn()).equals(CoConstDef.FLAG_NO) && !CommonFunction.isAdmin() && !isPermission) {
				project.setPermission(0);
				project.setStatusPermission(0);
			} else {
				if (!CommonFunction.isAdmin() && !isPermission) {
					project.setStatusPermission(0);
				} else {
					project.setStatusPermission(1);
				}
				project.setPermission(1);
			}
		}
		
		List<String> reqPerUserIds = projectMapper.selectRequestProjectPermissionList(project.getPrjId(), CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REQUEST);
		if (CollectionUtils.isNotEmpty(reqPerUserIds)) {
			project.setReqPerUserIds(reqPerUserIds);
			boolean isExist = false;
			if (project.getCreator().equals(loginUserName())) {
				isExist = true;
			}
			if (CollectionUtils.isNotEmpty(watcherList)) {
				int cnt = watcherList.stream().filter(e -> e.getPrjUserId().equals(loginUserName())).collect(Collectors.toList()).size();
				if (cnt > 0) {
					isExist = true;
				}
			}
			if (isExist) {
				String reqPerUserNms = "";
				for (String userId : reqPerUserIds) {
					T2Users user = new T2Users();
					user.setUserId(userId);
					user = t2UserService.getUser(user);
					if (!isEmpty(user.getUserName())) {
						if (!isEmpty(reqPerUserNms)) {
							reqPerUserNms += ", ";
						}
						reqPerUserNms += user.getUserName();
					}
				}
				if (!isEmpty(reqPerUserNms)) {
					project.setReqPerUserNms(reqPerUserNms);
				}
			}
		}
		
		List<String> rejectUserIds = projectMapper.selectRequestProjectPermissionList(project.getPrjId(), "REJ");
		if (CollectionUtils.isNotEmpty(rejectUserIds)) {
			String rejUserName = "";
			for (String userId : rejectUserIds) {
				if (userId.equalsIgnoreCase(loginUserName())) {
					T2Users user = new T2Users();
					user.setUserId(userId);
					user = t2UserService.getUser(user);
					if (!isEmpty(user.getUserName())) {
						rejUserName = userId + "|" + user.getUserName();
						break;
					}
				}
			}
			if (!isEmpty(rejUserName)) {
				project.setRejPerUserNm(rejUserName);
			}
		}
		
		project.setStandardScore(null);
		return project;
	}
	
	@Override
	public Map<String, Object> getIdentificationGridList(ProjectIdentification identification) {
		return getIdentificationGridList(identification, false);
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> getIdentificationGridList(ProjectIdentification identification, boolean multiUIFlag) {
		final HashMap<String, Object> map = new HashMap<>();
		List<ProjectIdentification> list = null;
		final Map<String, OssMaster> ossInfoMap = CoCodeManager.OSS_INFO_UPPER;
		
		identification.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);
		
		if (CoCodeManager.CD_ROLE_OUT_LICENSE_ID_LIST != null && !CoCodeManager.CD_ROLE_OUT_LICENSE_ID_LIST.isEmpty()) {
			identification.setRoleOutLicenseIdList(CoCodeManager.CD_ROLE_OUT_LICENSE_ID_LIST);
		}
		
		final boolean isLoadFromProject = isEmpty(identification.getReferenceId()) && !isEmpty(identification.getRefPrjId());
		
		if (isLoadFromProject) {
			identification.setReferenceId(identification.getRefPrjId());
		}
		
		final boolean isApplyFromBat = isEmpty(identification.getReferenceId()) && !isEmpty(identification.getRefBatId());
		
		if (isApplyFromBat) {
			identification.setReferenceId(identification.getRefBatId());
		}

		// bom 일시
		if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(identification.getReferenceDiv()) || CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM.equals(identification.getReferenceDiv()) || CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM.equals(identification.getReferenceDiv())) {
			Map<String, String> obligationTypeMergeMap = new HashMap<>();
			final String reqMergeFlag = identification.getMerge();
			
			List<Vulnerability> securityDataList = projectMapper.selectMaxScoreSecurityListForProject(identification);
			List<OssComponents> osvDataList = osvDataService.getSecurityVulnerabilityList(null, identification, identification.getReferenceId(), 1, false);
			List<Vulnerability> osvSecurityDataList = null;
			
			if (CollectionUtils.isNotEmpty(osvDataList)) {
				osvSecurityDataList = CollectionUtils.isEmpty(osvDataList) ? new ArrayList<>() :
									    osvDataList.stream()
									        .map(osvData -> {
									            Vulnerability vuln = new Vulnerability();
									            vuln.setOssName(osvData.getOssName());
									            vuln.setOssVersion(osvData.getOssVersion());
									            vuln.setCveId(osvData.getCveId());
									            vuln.setCvssScore(osvData.getCvssScore());
									            vuln.setVulnerabilityResolution(osvData.getVulnerabilityResolution());
									            vuln.setGroupKeyId(osvData.getGroupKeyId());
									            return vuln;
									        })
									        .collect(Collectors.toList());
			}
			
			Map<String, Vulnerability> securityDataMap = new HashMap<>();
			if (CollectionUtils.isNotEmpty(securityDataList) || CollectionUtils.isNotEmpty(osvSecurityDataList)) {
				if (CollectionUtils.isEmpty(securityDataList)) {
					securityDataList = new ArrayList<>();
					securityDataList.addAll(osvSecurityDataList);
				} else {
					if (CollectionUtils.isNotEmpty(osvSecurityDataList)) {
						Set<String> existingKeys = new HashSet<>();
						for (Vulnerability item : securityDataList) {
							item.setGroupKeyId(item.getCveId());
						    String uniqueKey = generateKey(item.getOssName(), item.getOssVersion(), item.getCveId(), null);
						    existingKeys.add(uniqueKey);
						}
						for (Vulnerability item : osvSecurityDataList) {
							String uniqueKey = generateKey(item.getOssName(), item.getOssVersion(), item.getCveId(), null);
							if (existingKeys.add(uniqueKey)) {
								securityDataList.add(item);
							}
						}
						securityDataList.sort(Comparator
								.comparing(Vulnerability::getOssName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
								.thenComparing(Vulnerability::getOssVersion, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
								.thenComparing(Vulnerability::getGroupKeyId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
								.thenComparing(item -> {
							        String cveId = item.getCveId();
							        String groupKeyId = item.getGroupKeyId();
							        return (!isEmpty(cveId) && !isEmpty(groupKeyId) && cveId.trim().equalsIgnoreCase(groupKeyId.trim())) ? 0 : 1;
								})
								.thenComparing(Vulnerability::getCveId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
							);
					}
				}
				
				securityDataMap = securityDataList.stream()
								        .filter(v -> !"Fixed".equalsIgnoreCase(v.getVulnerabilityResolution()))
								        .filter(v -> !isEmpty(v.getCvssScore()))
								        .collect(Collectors.toMap(
								            v -> (v.getOssName() + "_" + avoidNull(v.getOssVersion())).toUpperCase(),
								            v -> v,
								            (existing, replacement) -> {
								            	double score1 = CommonFunction.isBigDecimal(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
								                double score2 = CommonFunction.isBigDecimal(replacement.getCvssScore()) ? Double.parseDouble(String.valueOf(replacement.getCvssScore())) : 0.0;
								                return score1 >= score2 ? existing : replacement;
								            }
								        ));
			}
			
			if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(identification.getReferenceDiv())) {
				list = projectMapper.selectBomList(identification);
				final Comparator<ProjectIdentification> compare = Comparator
						.comparing(ProjectIdentification::getLicenseTypeIdx)
						.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getOssVersion, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder())
						.thenComparing(ProjectIdentification::getMergeOrder);
				list.sort(compare);
				
				// For loading 3rd Party ID
				ProjectIdentification thirdPartyOssListParam = new ProjectIdentification();
				thirdPartyOssListParam.setReferenceId(identification.getReferenceId());
				thirdPartyOssListParam.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);

				List<ProjectIdentification> thirdList = null;
				Map<String, Object> thirdlistMap = getIdentificationGridList(thirdPartyOssListParam);
				Map<String, String> thirdPartyNameListByOssMap = new HashMap<>();
				final String keySeparater = ":::";
				if (thirdlistMap != null && (thirdlistMap.containsKey("mainData") || thirdlistMap.containsKey("rows"))) {
					thirdList = (List<ProjectIdentification>) thirdlistMap.get(thirdlistMap.containsKey("mainData") ? "mainData" : "rows");
					if (thirdList != null) {
						thirdList.stream().filter(bean -> CoConstDef.FLAG_NO.equals(avoidNull(bean.getExcludeYn(), CoConstDef.FLAG_NO))).forEach(bean -> {
							String value = bean.getRefPartnerId();
							if (value != null) {
								String rowOssName = avoidNull(bean.getOssName()).toUpperCase();
								String rowOssVersion = avoidNull(bean.getOssVersion()).toUpperCase();
								String strKey = rowOssName + keySeparater + rowOssVersion + keySeparater;
								if (isEmpty(rowOssName) || "-".equals(rowOssName)) {
									String rowOssLicense = avoidNull(bean.getLicenseName()).toUpperCase();
									strKey = rowOssName + keySeparater + rowOssVersion + keySeparater + rowOssLicense;
								}
								thirdPartyNameListByOssMap.put(strKey, thirdPartyNameListByOssMap.containsKey(strKey) ? thirdPartyNameListByOssMap.get(strKey) + "," + value : value);
							}
						});
					}
				}
				
				// bom merge 버튼을 클릭하고, 표시대상이 있을 경우, 기존에 저장되어 있는 내용을 취득한다.
				// need check의 저장값을 유지하기 위함
				if (CoConstDef.FLAG_YES.equals(reqMergeFlag) && list != null && !list.isEmpty()) {
					identification.setMerge(CoConstDef.FLAG_NO);
					List<ProjectIdentification> bomBeforeList = projectMapper.selectBomList(identification);
					bomBeforeList.sort(compare);
					
					if (bomBeforeList != null) {
						bomBeforeList.forEach(_orgIdentificationBean -> {
							obligationTypeMergeMap.put(_orgIdentificationBean.getRefComponentId(), _orgIdentificationBean.getObligationType());
						});
					}
				}
				
				Map<String, ProjectIdentification> mergeDepMap = new HashMap<>();
				Map<String, ProjectIdentification> batMergeSrcMap = new HashMap<>();
				Map<String, ProjectIdentification> batMergePartnerMap = new HashMap<>();
				
				Map<String, List<OssComponentsLicense>> bomLicenseMap = new HashMap<>();
				List<OssComponentsLicense> bomLicenseList = projectMapper.selectBomLicenseList(identification);
				
				bomLicenseList.forEach(ocl -> {
					String key = ocl.getComponentId();
					List<OssComponentsLicense> bomLicenses = null;
					if (bomLicenseMap.containsKey(key)) {
						bomLicenses = bomLicenseMap.get(ocl.getComponentId());
					} else {
						bomLicenses = new ArrayList<>();
					}
					bomLicenses.add(ocl);
					bomLicenseMap.put(key, bomLicenses);
				});
				
				for (ProjectIdentification ll : list) {
				    ll.setLicenseId(CommonFunction.removeDuplicateStringToken(ll.getLicenseId(), ","));
					ll.setLicenseName(CommonFunction.removeDuplicateStringToken(ll.getLicenseName(), ","));
	  				ll.setCopyrightText(ll.getCopyrightText());
					ll.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);

					if (bomLicenseMap.containsKey(ll.getComponentId())) {
						ll.setOssComponentsLicenseList(bomLicenseMap.get(ll.getComponentId()));
						ll.setObligationLicense(CoConstDef.FLAG_YES.equals(ll.getAdminCheckYn()) ? CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK : CommonFunction.checkObligationSelectedLicense(bomLicenseMap.get(ll.getComponentId())));
					}

					if (!isEmpty(ll.getLicenseId())) {
						boolean licenseTextFlag = false;
						for (String licenseId : ll.getLicenseId().split(",")) {
							LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_BY_ID.get(licenseId);
							if (licenseMaster != null && !isEmpty(licenseMaster.getLicenseText())) {
								licenseTextFlag = true;
								break;
							}
						}
						if (!licenseTextFlag) {
							ll.setNotAdminCheck(CoConstDef.FLAG_YES);
						} else {
							ll.setNotAdminCheck(CoConstDef.FLAG_NO);
						}
					}
					
					if (CoConstDef.FLAG_YES.equals(reqMergeFlag)) {
						if (obligationTypeMergeMap.containsKey(ll.getComponentId())) {
							ll.setObligationType(obligationTypeMergeMap.get(ll.getComponentId()));
						} else {
							ll.setObligationType(ll.getObligationLicense());
						}
					}
					
					// grouping 된 file path를 br tag로 변경
					ll.setFilePath(CommonFunction.lineReplaceToBR(ll.getFilePath()));
					
					if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(ll.getReferenceDiv())) {
						if (!batMergeSrcMap.containsKey(ll.getOssName().toUpperCase())) {
							batMergeSrcMap.put(ll.getOssName().toUpperCase(), ll);
						} else if (StringUtil.compareTo(ll.getOssVersion(), batMergeSrcMap.get(ll.getOssName().toUpperCase()).getOssVersion()) > 0) {
							batMergeSrcMap.replace(ll.getOssName().toUpperCase(), ll);
						}
					} else if (CoConstDef.CD_DTL_COMPONENT_ID_PARTNER.equals(ll.getReferenceDiv())) {
						if (!batMergePartnerMap.containsKey(ll.getOssName().toUpperCase())) {
							batMergePartnerMap.put(ll.getOssName().toUpperCase(), ll);
						} else if (StringUtil.compareTo(ll.getOssVersion(), batMergePartnerMap.get(ll.getOssName().toUpperCase()).getOssVersion()) > 0) {
							batMergePartnerMap.replace(ll.getOssName().toUpperCase(), ll);
						}
					}
					
					if (CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(ll.getRefDiv())) {
						String _key = ll.getOssName() + "-" + avoidNull(ll.getOssVersion());
						mergeDepMap.put(_key, ll);
					}
				}
				
				// bat merget
				// bat 분석 결과 중에서 oss version이 명시되지 않고, src 또는 3rd party에 동일한 oss 가 존재하는 경우
				// bat 분석 결과를 src 또는 3rd party에 merge 한다.
				List<ProjectIdentification> _list = new ArrayList<>();
				List<String> adminCheckList = new ArrayList<>();
				List<ProjectIdentification> groupList = null;
				Map<String, List<ProjectIdentification>> srcSameLicenseMap = new HashMap<>();
				List<String> egnoreList = new ArrayList<>();
				
				for (ProjectIdentification ll : list) {
					
					// 이미 추가된 oss의 경우
					if (egnoreList.contains(ll.getComponentId())) {
						continue;
					}
					
					int addIdx = -1;
					String ossRestriction = "";
					
					if (!isEmpty(ll.getOssName())) {
						String key = (ll.getOssName() + "_" + avoidNull(ll.getOssVersion())).toUpperCase();
						if (ossInfoMap.containsKey(key)) {
							ossRestriction = ossInfoMap.get(key).getRestriction();
						}
						if (securityDataMap.containsKey(key)) {
							Vulnerability om = securityDataMap.get(key);
							ll.setCveId(om.getCveId());
							ll.setCvssScore(om.getCvssScore());
							ll.setVulnYn(CoConstDef.FLAG_YES);
						}
						String mergeKey = ll.getOssName().toUpperCase();
						// main oss로 표시되는 bat oss의 version이 명시되어 있지 않은 경우
						if (CoConstDef.CD_DTL_COMPONENT_ID_BAT.equals(ll.getReferenceDiv()) && isEmpty(ll.getMergePreDiv()) && isEmpty(ll.getOssVersion())) {
							ProjectIdentification refBean = null;
							
							if ( batMergeSrcMap.containsKey(mergeKey)) {
								// bat => src
								refBean = batMergeSrcMap.get(mergeKey);
								
								// 설정된 license가 상이하고, bat와 동일한 license가 src에 존재한다면 (최상위 버전이 아닌경우)
								// continue하고 다음 loop에서 merge
								if (!CommonFunction.isSameLicense(refBean.getOssComponentsLicenseList(), ll.getOssComponentsLicenseList())) {
									String ossNameAndVersion = findBatOssOtherVersionWithLicense(ll, refBean, list);
									
									if (!isEmpty(ossNameAndVersion)) {
										List<ProjectIdentification> _batList = null;
										
										if (srcSameLicenseMap.containsKey(ossNameAndVersion)) {
											_batList = srcSameLicenseMap.get(ossNameAndVersion);
											_batList.add(ll);
											srcSameLicenseMap.replace(ossNameAndVersion, _batList);
										} else {
											_batList = new ArrayList<>();
											_batList.add(ll);
											srcSameLicenseMap.put(ossNameAndVersion, _batList);
										}
										
										continue;
									}
								}
								
								ll.setOssId(refBean.getOssId());
								ll.setOssName(refBean.getOssName());
								ll.setOssVersion(refBean.getOssVersion());
								ll.setOssComponentsLicenseList(refBean.getOssComponentsLicenseList());
								
								// 순서 정렬
								addIdx = findOssAppendIndex(CoConstDef.CD_DTL_COMPONENT_ID_SRC, refBean.getComponentId(), list);
								
								if (addIdx > -1) {
									addIdx = addIdx +1;
									ll.setGroupingColumn(refBean.getOssName() + refBean.getOssVersion());
								}					
							} else if ( batMergePartnerMap.containsKey(mergeKey)) {
								// 3rd => bat
								refBean = batMergePartnerMap.get(mergeKey);

								// 3rd에 같은 그룹으로 묶여 있는 모든 oss list를 취득
								ll.setGroupingColumn(refBean.getOssName() + refBean.getOssVersion());
								ll.setOssName(refBean.getOssName());
								ll.setOssVersion(refBean.getOssVersion());
								ll.setOssId(refBean.getOssId());
								
								// bin 에 누락된 정보를 3rd의 첫번재 row에서 채워 넣는다.
								// DOWNLOAD_LOCATION
								if (isEmpty(ll.getDownloadLocation())) {
									ll.setDownloadLocation(refBean.getDownloadLocation());
								}
								
								// HOMEPAGE
								if (isEmpty(ll.getHomepage())) {
									ll.setHomepage(refBean.getHomepage());
								}
								
								// license 정보
								ll.setOssComponentsLicenseList(refBean.getOssComponentsLicenseList());
								ll.setLicenseName(refBean.getLicenseName());
								ll.setCopyrightText(refBean.getCopyrightText());
								
								ll.setObligationLicense(refBean.getObligationLicense());
								ll.setObligationType(refBean.getObligationType());
								
								// 3rd party의 우선순위가 가장 낮기 때문에, 복수건을 취득하는 경우는 없지만, 기능 확장을 고려해서 list 형으로 반환
								groupList = findOssGroupList(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, batMergePartnerMap.get(mergeKey).getOssName(), batMergePartnerMap.get(mergeKey).getOssVersion(), list);
								
								if (groupList != null && !groupList.isEmpty()) {
									for (ProjectIdentification _groupBean : groupList) {
										egnoreList.add(_groupBean.getComponentId());
									}
								}
							}
						} 
						// 3rd party의 경우, bat에 동일한 oss가 없을 경우만 추가 (정렬)
						else if (CoConstDef.CD_DTL_COMPONENT_ID_PARTNER.equals(ll.getReferenceDiv()) && isEmpty(ll.getMergePreDiv()) ) {
							if (existsBatOSS(ll.getOssName(), list)) {
								continue;
							}
						}
					}

					// Set 3rd Party IDs
					String rowOssName = avoidNull(ll.getOssName()).toUpperCase();
					String rowOssVersion = avoidNull(ll.getOssVersion()).toUpperCase();
					String strKey = rowOssName + keySeparater + rowOssVersion + keySeparater;
					if (isEmpty(rowOssName) || rowOssName.equals("-")) {
						String rowOssLicense = avoidNull(ll.getLicenseName()).toUpperCase();
						strKey = rowOssName + keySeparater + rowOssVersion + keySeparater + rowOssLicense;
					}
					if (thirdPartyNameListByOssMap.containsKey(strKey)) {
						ll.setRefPartnerId(thirdPartyNameListByOssMap.get(strKey));
					}
					// License Restriction 저장
					ll.setRestriction(CommonFunction.setLicenseRestrictionListById(ll.getLicenseId(), ossRestriction));
					
					if (addIdx > -1) {
						if (addIdx > _list.size() -1) {
							_list.add(ll);
						} else {
							_list.add(addIdx, ll);
						}
					} else {
						_list.add(ll);
						
						if (groupList != null && !groupList.isEmpty()) {
							_list.addAll(groupList);
						}
					}
					
					if (CoConstDef.FLAG_YES.equals(ll.getAdminCheckYn())) {
						adminCheckList.add(ll.getComponentId());
					}
				}
				
				// src oss중에서 bat와 merge할 수 있는 동일한 oss에 최신 version 외 라이선스까지 동일한 bat가 존재하는 경우
				if (!srcSameLicenseMap.isEmpty()) {
					List<ProjectIdentification> _tmp = new ArrayList<>();
					
					for (ProjectIdentification bean : _list) {
						_tmp.add(bean);
						String _key = bean.getOssName() + "-" + avoidNull(bean.getOssVersion());
						
						if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(bean.getReferenceDiv()) && srcSameLicenseMap.containsKey(_key)) {
							for (ProjectIdentification _mergeBean : srcSameLicenseMap.get(_key)) {
								_mergeBean.setOssId(bean.getOssId());
								_mergeBean.setOssName(bean.getOssName());
								_mergeBean.setOssVersion(bean.getOssVersion());
								_mergeBean.setOssComponentsLicenseList(bean.getOssComponentsLicenseList());
								_mergeBean.setGroupingColumn(bean.getGroupingColumn()); // 순서 정렬
								
								_tmp.add(_mergeBean);
							}
						}
					}
					
					_list = _tmp;
				}
				map.put("rows", _list);

				if (adminCheckList.size() > 0) {
					map.put("adminCheckList", adminCheckList);
				}
			} else {
				list = projectMapper.selectOtherBomList(identification);
				final Comparator<ProjectIdentification> compare = Comparator
						.comparing(ProjectIdentification::getLicenseTypeIdx)
						.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getOssVersion, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder());
				list.sort(compare);
				
				List<String> adminCheckList = new ArrayList<>();
				Map<String, List<OssComponentsLicense>> bomLicenseMap = new HashMap<>();
				List<OssComponentsLicense> bomLicenseList = projectMapper.selectBomLicenseList(identification);
				
				bomLicenseList.forEach(ocl -> {
					String key = ocl.getComponentId();
					List<OssComponentsLicense> bomLicenses = null;
					if (bomLicenseMap.containsKey(key)) {
						bomLicenses = bomLicenseMap.get(ocl.getComponentId());
					} else {
						bomLicenses = new ArrayList<>();
					}
					bomLicenses.add(ocl);
					bomLicenseMap.put(key, bomLicenses);
				});
				
				for (ProjectIdentification ll : list) {
					String ossRestriction = "";
					String key = (ll.getOssName() + "_" + avoidNull(ll.getOssVersion())).toUpperCase();
					
					if (ossInfoMap.containsKey(key)) {
						ossRestriction = ossInfoMap.get(key).getRestriction();
					}
					
					if (securityDataMap.containsKey(key)) {
						Vulnerability om = securityDataMap.get(key);
						ll.setCveId(om.getCveId());
						ll.setCvssScore(om.getCvssScore());
						ll.setVulnYn(CoConstDef.FLAG_YES);
					}
					
					ll.setLicenseId(CommonFunction.removeDuplicateStringToken(ll.getLicenseId(), ","));
					ll.setLicenseName(CommonFunction.removeDuplicateStringToken(ll.getLicenseName(), ","));
	  				ll.setCopyrightText(ll.getCopyrightText());
					ll.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);

					if (bomLicenseMap.containsKey(ll.getComponentId())) {
						ll.setOssComponentsLicenseList(bomLicenseMap.get(ll.getComponentId()));
						ll.setObligationLicense(CoConstDef.FLAG_YES.equals(ll.getAdminCheckYn()) ? CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK : CommonFunction.checkObligationSelectedLicense(bomLicenseMap.get(ll.getComponentId())));
					}
					
					if (!isEmpty(ll.getLicenseId())) {
						boolean licenseTextFlag = false;
						for (String licenseId : ll.getLicenseId().split(",")) {
							LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_BY_ID.get(licenseId);
							if (licenseMaster != null && !isEmpty(licenseMaster.getLicenseText())) {
								licenseTextFlag = true;
								break;
							}
						}
						if (!licenseTextFlag) {
							ll.setNotAdminCheck(CoConstDef.FLAG_YES);
						} else {
							ll.setNotAdminCheck(CoConstDef.FLAG_NO);
						}
					}
					
					if (CoConstDef.FLAG_YES.equals(reqMergeFlag)) {
						if (obligationTypeMergeMap.containsKey(ll.getComponentId())) {
							ll.setObligationType(obligationTypeMergeMap.get(ll.getComponentId()));
						} else {
							ll.setObligationType(ll.getObligationLicense());
						}
					}
					
					// grouping 된 file path를 br tag로 변경
					ll.setFilePath(CommonFunction.lineReplaceToBR(ll.getFilePath()));
					
					// License Restriction 저장
					ll.setRestriction(CommonFunction.setLicenseRestrictionListById(ll.getLicenseId(), ossRestriction));
					
					if (CoConstDef.FLAG_YES.equals(ll.getAdminCheckYn())) {
						adminCheckList.add(ll.getComponentId());
					}
				};
				
				map.put("rows", list);

				if (adminCheckList.size() > 0) {
					map.put("adminCheckList", adminCheckList);
				}
			}
		} else { // bom 외 서브 그리드
			// bat oss list를 대상
			// 정렬 순서를 변경한다.
			if (CoConstDef.CD_DTL_COMPONENT_ID_BAT.equals(identification.getReferenceDiv()) 
					|| CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(identification.getReferenceDiv())
					|| CoConstDef.CD_DTL_COMPONENT_BAT.equals(identification.getReferenceDiv())) {
				identification.setSortAndroidFlag(CoConstDef.FLAG_YES);
			}
			
			String loadToListComment = "";
			if (!isEmpty(identification.getRefPrjId()) &&
					(CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(identification.getReferenceDiv()) 
							|| CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(identification.getReferenceDiv()) 
							|| CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(identification.getReferenceDiv()))) {
				loadToListComment = "(From Prj " + identification.getRefPrjId() + ")";
			}
			
			HashMap<String, Object> subMap = new HashMap<String, Object>();
			
			// src, bin, bin(android) 의 경우만 comment를 포함한다.
			if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(identification.getReferenceDiv()) 
					|| CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(identification.getReferenceDiv())
					|| CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(identification.getReferenceDiv())
					|| CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(identification.getReferenceDiv())) {
				identification.setIncCommentsFlag(CoConstDef.FLAG_YES);
			}
			
			list = projectMapper.selectIdentificationGridList(identification);
			list.sort(Comparator.comparing(ProjectIdentification::getComponentId));
			
			if (list != null && !list.isEmpty()) {
				ProjectIdentification param = new ProjectIdentification();
				OssMaster ossParam = new OssMaster();
				Map<String, Object> ossInfoCheckMap = new HashMap<>();
				
				for (ProjectIdentification project : list){
					String _test = project.getOssName().trim() + "_" + project.getOssVersion().trim();
					String _test2 = project.getOssName().trim() + "_" + project.getOssVersion().trim() + ".0";
					String licenseDiv = "";
					
					if (CoCodeManager.OSS_INFO_UPPER.containsKey(_test.toUpperCase())){
						licenseDiv = CoCodeManager.OSS_INFO_UPPER.get(_test.toUpperCase()).getLicenseDiv(); 
					} else if (CoCodeManager.OSS_INFO_UPPER.containsKey(_test2.toUpperCase())){
						licenseDiv = CoCodeManager.OSS_INFO_UPPER.get(_test2.toUpperCase()).getLicenseDiv();
					}
					
					project.setLicenseDiv(licenseDiv);
					
					String key = project.getOssName() + "_" + avoidNull(project.getOssVersion(), "-");
 					if (!isEmpty(project.getOssName()) && !project.getOssName().equals("-") && !CoConstDef.FLAG_YES.equals(avoidNull(project.getExcludeYn())) && !ossInfoCheckMap.containsKey(key)) {
 						ossInfoCheckMap.put(key, "");
 					}
					
					String comments = "";
					if (!isEmpty(loadToListComment)) {
						comments = loadToListComment;
						if (!isEmpty(project.getComments())) {
							comments += " " + project.getComments();
						}
					} else {
						if (!isEmpty(project.getComments())) {
							comments += " " + project.getComments();
						}
					}
					
					if (!isEmpty(comments)) {
						project.setComments(comments);
					}
					
					if (CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(identification.getReferenceDiv())) {
						project.setDependencies(avoidNull(project.getDependencies()));
					}
					
					param.addComponentIdList(project.getComponentId());
					
					if (!isEmpty(project.getOssId())) {
						ossParam.addOssIdList(project.getOssId());
					}
					
//					String key2 = (project.getOssName() + "_" + avoidNull(project.getOssVersion())).toUpperCase();
//					if (securityDataMap.containsKey(key2)) {
//						Vulnerability om = securityDataMap.get(key2);
//						project.setCveId(om.getCveId());
//						project.setCvssScore(om.getCvssScore());
//						project.setVulnYn(CoConstDef.FLAG_YES);
//					}
				}
				
				// oss id로 oss master에 등록되어 있는 라이선스 정보를 취득
				Map<String, OssMaster> componentOssInfoMap = null;
				
				if (ossParam.getOssIdList() != null && !ossParam.getOssIdList().isEmpty()) {
					componentOssInfoMap = ossService.getBasicOssInfoListById(ossParam);
				}
				
				Map<String, List<ProjectIdentification>> licenseMap = new HashMap<>();
				List<ProjectIdentification> licenseList = projectMapper.identificationSubGrid(param);
				
				for (ProjectIdentification ocl : licenseList) {
					String key = ocl.getComponentId();
					List<ProjectIdentification> bomLicenses = null;
					if (licenseMap.containsKey(key)) {
						bomLicenses = licenseMap.get(ocl.getComponentId());
					} else {
						bomLicenses = new ArrayList<>();
					}
					ocl.setEditable(CoConstDef.FLAG_YES);
					bomLicenses.add(ocl);
					licenseMap.put(key, bomLicenses);
				}
				
				for (ProjectIdentification bean : list) {
					if (licenseMap.containsKey(bean.getComponentId())) {
						bean.setComponentLicenseList(licenseMap.get(bean.getComponentId()));
					}
				}
				
				licenseMap = null;
				
//				for (ProjectIdentification licenseBean : licenseList) {
//					for (ProjectIdentification bean : list) {
//						if (licenseBean.getComponentId().equals(bean.getComponentId())) {
//							// 수정가능 여부 초기설정
//							licenseBean.setEditable(CoConstDef.FLAG_YES);
//							bean.addComponentLicenseList(licenseBean);
//							
//							break;
//						}
//					}
//				}
				
				// license 정보 등록
				for (ProjectIdentification bean : list) {
					if (bean.getComponentLicenseList() != null) {
						//String licenseText = "";
						String licenseCopy = "";
						
						String ossRestriction = "";
						String key = (bean.getOssName() + "_" + avoidNull(bean.getOssVersion())).toUpperCase();
						if (ossInfoMap.containsKey(key)) {
							ossRestriction = ossInfoMap.get(key).getRestriction();
						}
						
						// multi dual 라이선스의 경우, main row에 표시되는 license 정보는 OSS List에 등록되어진 라이선스를 기준으로 표시한다.
						// ossId가 없는 경우는 기본적으로 subGrid로 등록될 수 없다
						// 이짓거리를 하는 두번째 이유는, subgrid 에서 사용자가 추가한 라이선스와 oss 에 등록되어 있는 라이선스를 구분하기 위함
						if (componentOssInfoMap == null) {
							componentOssInfoMap = new HashMap<>();
						}
						
						OssMaster ossBean = componentOssInfoMap.get(bean.getOssId());
						
						// Restriction 대응을 위해 (BOM 외 추가) License Id를 콤마 구분으로 격납
						String strLicenseIds = "";
						
						if (ossBean != null
								&& CoConstDef.LICENSE_DIV_MULTI.equals(ossBean.getLicenseDiv())
								&& ossBean.getOssLicenses() != null && !ossBean.getOssLicenses().isEmpty()) {
							for (OssLicense ossLicenseBean : ossBean.getOssLicenses()) {
								
								if (!isEmpty(ossLicenseBean.getOssCopyright())) {
									licenseCopy += (!isEmpty(licenseCopy) ? "\r\n" : "") + ossLicenseBean.getOssCopyright();
								}
								
								//삭제 불가 처리
								for (ProjectIdentification licenseBean : bean.getComponentLicenseList()) {
									// license index 까지 비교하는 이유는
									// multi dual 혼용인 경우, 동일한 라이선스가 두번 등록 될 수 있기 때문
									if (ossLicenseBean.getLicenseId().equals(licenseBean.getLicenseId()) 
											&& ossLicenseBean.getOssLicenseIdx().equals(licenseBean.getRnum())) {
										licenseBean.setEditable(CoConstDef.FLAG_NO);
										break;
									}
								}
								
								// Restriction 설정을 위해 license id 격납
								if (!isEmpty(ossLicenseBean.getLicenseId())) {
									strLicenseIds += (!isEmpty(strLicenseIds) ? "," : "") + ossLicenseBean.getLicenseId();
								}
								
							}
							
							// 어짜피 여기서 설정하는 라이선스 이름은 의미가 없음
							if (bean.getComponentLicenseList() != null && bean.getComponentLicenseList().size() == 1 && bean.getComponentLicenseList().get(0) != null) {
								bean.setLicenseName(bean.getComponentLicenseList().get(0).getLicenseName());
							} else if (CoConstDef.LICENSE_DIV_MULTI.equals(ossBean.getLicenseDiv())) {
								bean.setLicenseName(CommonFunction.makeLicenseExpressionIdentify(bean.getComponentLicenseList(), ","));
							} else {
								// TODO - 여기 수정하면 될거 같음.. multiUIFlag
								bean.setLicenseName(CommonFunction.makeLicenseExpression(ossBean.getOssLicenses()));
							}
						} else {
							for (ProjectIdentification licenseBean : bean.getComponentLicenseList()) {
								if (!isEmpty(licenseBean.getCopyrightText())) {
									licenseCopy += (!isEmpty(licenseCopy) ? "\r\n" : "") + licenseBean.getCopyrightText();
								}

								// Restriction 설정을 위해 license id 격납
								if (!isEmpty(licenseBean.getLicenseId())) {
									strLicenseIds += (!isEmpty(strLicenseIds) ? "," : "") + licenseBean.getLicenseId();
								}
							}
							
							bean.setLicenseName(CommonFunction.makeLicenseExpressionIdentify(bean.getComponentLicenseList(), ","));
						}
						

						// Restriction 설정
						if (!isEmpty(strLicenseIds) || !isEmpty(ossRestriction)) {
							bean.setRestriction(CommonFunction.setLicenseRestrictionListById(strLicenseIds, ossRestriction));
						}
						
						// customBinary 설정
						if (CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(identification.getReferenceDiv())
								|| CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(identification.getReferenceDiv())) {
							bean.setCustomBinaryYn(CoConstDef.FLAG_YES);
						}
						
						// 3rd party의 경우 obligation 처리를 위해 license에 따른 obligation 설정을 추가
						if (CoConstDef.CD_DTL_COMPONENT_PARTNER.equals(identification.getReferenceDiv())) {
							bean.setObligationLicense(CommonFunction.checkObligationSelectedLicense2(bean.getComponentLicenseList()));
							
							if (isEmpty(bean.getObligationType())) {
								bean.setObligationType(bean.getObligationLicense());
							}
							
							// need check 인 경우
							if (CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK.equals(bean.getObligationLicense())) {
								if (CoConstDef.CD_DTL_OBLIGATION_NOTICE.equals(bean.getObligationType())) {
									bean.setNotify(CoConstDef.FLAG_YES);
									bean.setSource(CoConstDef.FLAG_NO);
								} else if (CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE.equals(bean.getObligationType())) {
									bean.setNotify(CoConstDef.FLAG_YES);
									bean.setSource(CoConstDef.FLAG_YES);
								} else if (CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK_SELECTED.equals(bean.getObligationType())) {
									bean.setNotify(CoConstDef.FLAG_NO);
									bean.setSource(CoConstDef.FLAG_NO);
								} else {
									bean.setNotify("");
									bean.setSource("");
								}
							}
						}
						
						// subGrid의 Item 추출을 위해 별도의 map으로 구성한다.
						// 부몬의 component_id를 key로 관리한다.
						subMap.put(bean.getGridId(), bean.getComponentLicenseList());
					} else {
						bean.setLicenseName("");
						
						subMap.put(bean.getGridId(), new ArrayList<ProjectIdentification>());
					}
					
					// bat 분석 결과의 경우
					if (!isEmpty(bean.getBatPercentage()) || !isEmpty(bean.getBatStringMatchPercentage())) {
						String batPercentageStr = avoidNull(bean.getBatStringMatchPercentage());
						
						if (CoConstDef.BAT_MATCHED_STR.equalsIgnoreCase(avoidNull(bean.getBatPercentage()).trim())) {
							batPercentageStr = CoConstDef.BAT_MATCHED_STR;
						} else if (!isEmpty(bean.getBatPercentage())) {
							batPercentageStr += " (" + bean.getBatPercentage() + ")";
						}

						bean.setBatStrPlus(batPercentageStr);
						
						// Change bat grid result percentage (UI) Number only
						if (!isEmpty(bean.getBatStringMatchPercentage())) {
							bean.setBatStringMatchPercentageFloat(bean.getBatStringMatchPercentage().replace("%", "").trim());
						}
						
					}
					
					// License Restriction 저장
					bean.setRestriction(CommonFunction.setLicenseRestrictionList(bean.getComponentLicenseList()));
					
					// comments가 null인 경우 grid에서 수정시 저정되지 않기 때문에, 공백으로 치환한다.
					bean.setComments(avoidNull(bean.getComments()));
				}
				

				// 다른 프로젝트에서 load한 경우 component id 초기화
				if (isLoadFromProject || isApplyFromBat) {
					subMap = new HashMap<>();

					// refproject id + "p" + componentid 로 component_id를 재생성 하고, 
					// license 의 경우 재성생한 component_id + 기존 license grid_id의 component_license_id 부분을 결합
					for (ProjectIdentification bean : list) {
						if (isLoadFromProject) {
							bean.setRefPrjId(identification.getRefPrjId());
						} else if (isApplyFromBat) {
							bean.setRefBatId(identification.getRefBatId());
						}
						
						String _compId = CoConstDef.GRID_NEWROW_DEFAULT_PREFIX;
						
						if (isLoadFromProject) {
							_compId += identification.getRefPrjId();
						} else if (isApplyFromBat) {
							_compId += identification.getRefBatId();
						}
						
						_compId += "p" + bean.getComponentId();
						
						bean.setComponentId("");
						bean.setGridId(_compId);

						if (bean.getComponentLicenseList()!=null){
							for (ProjectIdentification licenseBean : bean.getComponentLicenseList()) {
								licenseBean.setComponentId("");
								licenseBean.setGridId(_compId + "-"+ licenseBean.getComponentLicenseId());
							}
						}
						
						subMap.put(bean.getGridId(), bean.getComponentLicenseList());
					}
				}
			}
			
			// 편집중인 data 가 존재할 경우 append 한다.
			{
				if (identification.getMainDataGridList() != null) {
					for (ProjectIdentification bean : identification.getMainDataGridList()) {
						if (bean.getComponentLicenseList() == null || bean.getComponentLicenseList().isEmpty()){
							//멀티라이센스일 경우
							if (CoConstDef.LICENSE_DIV_MULTI.equals(bean.getLicenseDiv())){
								for (List<ProjectIdentification> comLicenseList : identification.getSubDataGridList()) {
									for (ProjectIdentification comLicense : comLicenseList) {
										if (bean.getComponentId().equals(comLicense.getComponentId())){
											bean.addComponentLicenseList(comLicense);
										}
									}
								}
							} else { //싱글라이센스일경우
								ProjectIdentification license = new ProjectIdentification();
								license.setComponentId(bean.getComponentId());
								license.setLicenseId(bean.getLicenseId());
								license.setLicenseName(bean.getLicenseName());
								license.setLicenseText(bean.getLicenseText());
								license.setCopyrightText(bean.getCopyrightText());
								license.setExcludeYn(bean.getExcludeYn());
								bean.addComponentLicenseList(license);
							}
						}
					}

					for (ProjectIdentification bean : identification.getMainDataGridList()) {
						list.add(0, bean);
						
						subMap.put(bean.getGridId(), bean.getComponentLicenseList());
					}
				}
			}
			
			// exclude row의 재정렬 (가장 마지막으로)
			List<ProjectIdentification> newSortList = new ArrayList<>();
			List<ProjectIdentification> excludeList = new ArrayList<>();
			
			for (ProjectIdentification bean : list) {
				if (CoConstDef.FLAG_YES.equals(bean.getExcludeYn())) {
					excludeList.add(bean);
				} else {
					newSortList.add(bean);
				}
			}
			
			newSortList.addAll(excludeList);
			list = newSortList;
			
			map.put("subData", subMap);
			map.put("mainData", list);
		}
		
		return map;
	}

	private String findAddedOssCopyright(String ossId, String licenseId, String ossCopyright) {
		if (!isEmpty(ossId) && !isEmpty(licenseId)) {
			OssMaster bean = CoCodeManager.OSS_INFO_BY_ID.get(ossId);
			if (bean != null) {
				for (OssLicense license : bean.getOssLicenses()) {
					if (licenseId.equals(license.getLicenseId()) && !isEmpty(license.getOssCopyright())) {
						return license.getOssCopyright();
					}
				}
			}
		}

		return ossCopyright;
	}
	
	private String findAddedOssCopyright(OssMaster oss, String licenseId, String ossCopyright) {
		if (oss == null || isEmpty(licenseId)) {
	        return ossCopyright;
	    }

	    for (OssLicense license : oss.getOssLicenses()) {
	        if (licenseId.equals(license.getLicenseId()) && !isEmpty(license.getOssCopyright())) {
	            return license.getOssCopyright();
	        }
	    }
	    return ossCopyright;
	}
	
	/**
	 * BAT와 동일한 OSS, license를 가지는 SRC 정보가 있는지 확인
	 * @param ll
	 * @param refBean
	 * @param list
	 * @return
	 */
	private String findBatOssOtherVersionWithLicense(ProjectIdentification ll, ProjectIdentification refBean, List<ProjectIdentification> list) {
		for (ProjectIdentification bean : list) {
			if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(bean.getReferenceDiv()) 
					&& bean.getOssName().equals(refBean.getOssName())
					&& !bean.getOssVersion().equals(refBean.getOssVersion())
					&& bean.getOssName().equals(ll.getOssName())) {
				if (CommonFunction.isSameLicense(bean.getOssComponentsLicenseList(), ll.getOssComponentsLicenseList())) {
					return bean.getOssName() + "-" + avoidNull(bean.getOssVersion());
				}
			}
		}
		
		return null;
	}
	
	private int findOssAppendIndex(String type, String componentId, List<ProjectIdentification> list) {
		int idx = 0;
		
		for (ProjectIdentification bean : list) {
			if (type.equals(bean.getReferenceDiv()) && componentId.equals(bean.getComponentId())) {
				return idx;
			}
			
			idx++;
		}
		
		return -1;
	}
	
	private List<ProjectIdentification> findOssGroupList(String type, String ossName, String ossVersion, List<ProjectIdentification> list) {
		String targetGroup = avoidNull(ossName) + avoidNull(ossVersion);
		List<ProjectIdentification> groupList = new ArrayList<>();
		
		for (ProjectIdentification bean : list) {
			if (type.equals(bean.getReferenceDiv()) && targetGroup.equalsIgnoreCase(bean.getGroupingColumn())) {
				groupList.add(bean);
			}
		}
		
		return groupList;
	}
	
	private boolean existsBatOSS(String ossName, List<ProjectIdentification> list) {
		for (ProjectIdentification bean : list) {
			if (CoConstDef.CD_DTL_COMPONENT_ID_BAT.equals(bean.getReferenceDiv()) && isEmpty(bean.getMergePreDiv()) && isEmpty(bean.getOssVersion())
					&& ossName.equalsIgnoreCase(bean.getOssName())) {
				return true;
			}
		}
		
		return false;
	}
	
	@Override
	public Map<String, String> getCategoryCodeToJson(String code) {
		Map<String, String> map = new LinkedHashMap<>();
		
		try {
			List<String> list = projectMapper.selectCategoryCode(code);
			String[] arr;
			
			for (String str : list) {
				arr = str.split("\\|");
				map.put(arr[0] + "|" + arr[1], arr[2]);
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}

		return map;
	}
	
	@Override
	public Map<String, List<Project>> getModelList(String prjId) {
		List<Project> modelList = projectMapper.selectModelList(prjId);
		
		HashMap<String, List<Project>> map = new HashMap<>();
		map.put("currentModelList", modelList);
		map.put("rows", modelList); // export, project 기본정보등 기존에 참조하고 있던 소스를 위해 rows를 유지
		map.put("delModelList", projectMapper.selectDeleteModelList(prjId));
		
		return map;
	}
	
	@Override
	@Cacheable(value="autocompleteCache", key="#root.methodName")
	public List<ProjectIdentification> getOssNames(ProjectIdentification identification) {
		return projectMapper.getOssNames(identification);
	}
	
	@Override
	public List<ProjectIdentification> getOssVersions(String ossName) {
		return projectMapper.getOssVersions(ossName);
	}
	
	@Override
	public OssNotice setCheckNotice(Project project) {
		OssNotice notice = new OssNotice();
		
		try {
			String prjId = project.getPrjId();
			notice = verificationService.selectOssNoticeOne2(prjId);
			
			String distributeType = avoidNull(project.getDistributeTarget(), CoConstDef.CD_DISTRIBUTE_SITE_SKS); // LGE, NA => LGE로 표기, SKS => SKS로 표기함.
			String distributeCode = CoConstDef.CD_DISTRIBUTE_SITE_SKS.equals(distributeType) ? CoConstDef.CD_NOTICE_DEFAULT_SKS : CoConstDef.CD_NOTICE_DEFAULT;
			
			if (isEmpty(notice.getCompanyNameFull()) 
					&& isEmpty(notice.getDistributionSiteUrl()) 
					&& isEmpty(notice.getEmail())
					&& isEmpty(notice.getAppended())
					&& CoConstDef.FLAG_NO.equals(notice.getEditNoticeYn())
					&& CoConstDef.FLAG_NO.equals(notice.getEditCompanyYn())
					&& CoConstDef.FLAG_NO.equals(notice.getEditDistributionSiteUrlYn())
					&& CoConstDef.FLAG_NO.equals(notice.getEditEmailYn())
					&& CoConstDef.FLAG_NO.equals(notice.getHideOssVersionYn())
					&& CoConstDef.FLAG_NO.equals(notice.getEditAppendedYn())
					&& (CoConstDef.CD_NOTICE_TYPE_GENERAL.equals(notice.getNoticeType()) || CoConstDef.CD_NOTICE_TYPE_NA.equals(notice.getNoticeType()))){
				// OSS_NOTICE와 OSS_NOTICE_NEW에 정보가 없을경우 default setting
				notice.setEditNoticeYn(CoConstDef.FLAG_NO);
				notice.setEditCompanyYn(CoConstDef.FLAG_YES);
				notice.setEditDistributionSiteUrlYn(CoConstDef.FLAG_YES);
				notice.setEditEmailYn(CoConstDef.FLAG_YES);
				notice.setHideOssVersionYn(CoConstDef.FLAG_YES);
				notice.setEditAppendedYn(CoConstDef.FLAG_NO);
				notice.setPrjId(project.getPrjId());
				
				if (isEmpty(notice.getCompanyNameFull())) {
					notice.setCompanyNameFull(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_FULLNAME));
				}
				
				if (isEmpty(notice.getDistributionSiteUrl())) {
					notice.setDistributionSiteUrl(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_DISTRIBUTE_SITE));
				}
				
				if (isEmpty(notice.getEmail())) {
					notice.setEmail(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_EMAIL));
				}
				
				if (isEmpty(notice.getAppended())){
					notice.setAppended(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_APPENDED));
				}
				
				notice.setNoticeFileFormat(new String[]{"chkAllowDownloadNoticeHTML"});
			} else if (CoConstDef.FLAG_YES.equals(notice.getEditNoticeYn())
					&& CoConstDef.CD_NOTICE_TYPE_GENERAL.equals(notice.getNoticeType())) {
				// modified OSS Notice 선택 시 hideOssVersionYn 기본값을 Y로 설정
				if (isEmpty(notice.getHideOssVersionYn())) {
					notice.setHideOssVersionYn(CoConstDef.FLAG_YES);
				}
			} else {
				if (!isEmpty(notice.getCompanyNameFull())){
					if (!isEmpty(notice.getEditCompanyYn()) && CoConstDef.FLAG_NO.equals(notice.getEditCompanyYn())) {
						notice.setEditCompanyYn(CoConstDef.FLAG_NO);
					} else {
						notice.setEditCompanyYn(CoConstDef.FLAG_YES);
					}
					notice.setEditNoticeYn(CoConstDef.FLAG_YES);
				}
				
				if (!isEmpty(notice.getDistributionSiteUrl())){
					if (!isEmpty(notice.getEditDistributionSiteUrlYn()) && CoConstDef.FLAG_NO.equals(notice.getEditDistributionSiteUrlYn())) {
						notice.setEditDistributionSiteUrlYn(CoConstDef.FLAG_NO);
					} else {
						notice.setEditDistributionSiteUrlYn(CoConstDef.FLAG_YES);
					}
					notice.setEditNoticeYn(CoConstDef.FLAG_YES);
				}
				
				if (!isEmpty(notice.getEmail())){
					if (!isEmpty(notice.getEditEmailYn()) && CoConstDef.FLAG_NO.equals(notice.getEditEmailYn())) {
						notice.setEditEmailYn(CoConstDef.FLAG_NO);
					} else {
						notice.setEditEmailYn(CoConstDef.FLAG_YES);
					}
					notice.setEditNoticeYn(CoConstDef.FLAG_YES);
				}
				
				if (!isEmpty(notice.getAppended())){
					if (!isEmpty(notice.getEditAppendedYn()) && CoConstDef.FLAG_NO.equals(notice.getEditAppendedYn())) {
						notice.setEditAppendedYn(CoConstDef.FLAG_NO);
					} else {
						notice.setEditAppendedYn(CoConstDef.FLAG_YES);
					}
					notice.setEditNoticeYn(CoConstDef.FLAG_YES);
				}
				
				if (CoConstDef.CD_NOTICE_TYPE_GENERAL_WITHOUT_OSS_VERSION.equals(project.getNoticeType())){
					notice.setHideOssVersionYn(CoConstDef.FLAG_YES);
					notice.setEditNoticeYn(CoConstDef.FLAG_YES);
				}
			}
			
			notice.setDefaultCompanyNameFull(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_FULLNAME));
			notice.setDefaultDistributionSiteUrl(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_DISTRIBUTE_SITE));
			notice.setDefaultEmail(CoCodeManager.getCodeExpString(distributeCode, CoConstDef.CD_DTL_NOTICE_DEFAULT_EMAIL));
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
		
		return notice;
	}
	
	@Override
	public Project getProjectBasicInfo(String prjId) {
		return projectMapper.selectProjectMaster2(prjId);
	}
	
	@Transactional
	@Override
	public void registVerifyContents(Project project) {
		projectMapper.updateVerifyContents(project);
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public History work(Object param) {
		History h = new History();
		
		if (Project.class.equals(param.getClass())) {
			Project vo = (Project) param;
			Project prj = getProjectDetail(vo);
			if (!isEmpty(vo.getLoginUserName())) {
				prj.setLoginUserName(vo.getLoginUserName());
			}
			if (!isEmpty(vo.getModifier())) {
				prj.setModifier(vo.getModifier());
			}
			prj.setModelList(projectMapper.selectModelList(prj.getPrjId()));
			h.sethKey(prj.getPrjId());
			h.sethTitle(prj.getPrjName());
			h.sethType(CoConstDef.EVENT_CODE_PROJECT);
			h.setModifier(prj.getLoginUserName());
			h.setModifiedDate(prj.getModifiedDate());
			h.sethComment("");
			h.sethData(prj);
		} else {
			List<ProjectIdentification> vo = (List<ProjectIdentification>) param;
			List<ProjectIdentification> data = getBomListExcel(vo.get(0));
			Project prj = new Project();
			prj.setPrjId(data.get(0).getReferenceId());
			prj = getProjectDetail(prj);
			
			h.sethKey(prj.getPrjId());
			h.sethTitle(prj.getPrjName());
			h.sethType(CoConstDef.EVENT_CODE_BOM);
			h.setModifier(prj.getLoginUserName());
			h.setModifiedDate(prj.getModifiedDate());
			h.sethComment("");
			h.sethData(data);
		}
		
		return h;
	}
	
	@Override
	public String getDivision(Project project) {
		String result = "";

		result = projectMapper.getDivision(project);

		return result;
	}
	
	@Override
	public void updateReviewer(Project project) {
		projectMapper.updateReviewer(project);
	}

	@Transactional
	@Override
	public void updateReject(Project project) {
		for (String prjId : project.getPrjIds()) {
			project.setPrjId(prjId);
			
			projectMapper.updateReject(project);
		}
	}	

	@Override
	public String getCategoryCode(String code, String gubun) {
		StringBuilder sb = new StringBuilder();

		try {
			List<String> list = projectMapper.selectCategoryCode(code);
			String[] arr;
			
			for (String str : list) {
				arr = str.split("\\|");
				
				if (CoConstDef.FLAG_YES.equals(gubun)) {
					sb.append("<option value=\"" + arr[1] + "\">" + arr[2] + "</option>");
				} else {
					sb.append(arr[1] + ":" + arr[2] + ";");
				}
			}
			
			return sb.toString();
		} catch (Exception e) {
			log.error(e.getMessage());
		}

		return sb.toString();
	}


	@Transactional
	@Override
	@CacheEvict(value="autocompleteProjectCache", allEntries=true)
	public void registProject(Project project) {
		//copy 건
		if ("true".equals(project.getCopy())) {
			String oldId = project.getPrjId();
			project.setPrjId(null);
			project.setCopyPrjId(oldId);
			project.setPublicYn(avoidNull(project.getPublicYn(), CoConstDef.FLAG_YES));
			// project master
			projectMapper.insertProjectMaster(project);
			
			String prjId = project.getPrjId();

			// notice type (packaging에서 project 기본정보로 이동되면서 추가해줘야함
			// verificationMapper에 insert가 있지만, 프로젝트 기본정보에서는 notice type만 결정하기 때문에 별도로 project mapper에 추가
			OssNotice noticeParam = new OssNotice();
			noticeParam.setPrjId(project.getPrjId());
			noticeParam.setNoticeType(avoidNull(project.getNoticeType(), CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL));
			
			if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(project.getNoticeType())) {
				noticeParam.setNoticeTypeEtc(project.getNoticeTypeEtc());
			}
			
			projectMapper.makeOssNotice(noticeParam);

			// project model insert
			if (project.getModelList().size() > 0) {
				for (Project modelBean : project.getModelList()) {
					modelBean.setPrjId(project.getPrjId());
					modelBean.setModelName(modelBean.getModelName().trim().toUpperCase().replaceAll("\t", ""));
					
					// copy 한 프로젝트의 경우, 배포사이트 연동 정보는 삭제한다.
					// 삭제된 이력이 있는 모델은 추가할 필요 없음
					if (CoConstDef.FLAG_YES.equals(modelBean.getDelYn())) {
						continue;
					}
					
					modelBean.setModifier(null);
					modelBean.setModifiedDate(null);
					modelBean.setOsddSyncYn(null);
					modelBean.setOsddSyncTime(null);
					
					projectMapper.insertProjectModel(modelBean);
				}
			}
			

			// project watcher insert
			if (project.getWatchers()!= null) { // Project 신규 등록과 동일하게 watcher 추가
				ArrayList<Map<String, String>> divisionList = new ArrayList<Map<String, String>>();
				ArrayList<Map<String, String>> emailList = new ArrayList<Map<String, String>>();
				String[] arr;
				
				List<String> watchers = new ArrayList<>();
				List<String> emailWatcher = new ArrayList<>();
				
				for (String watcher : project.getWatchers()) {
					if (watcher.endsWith("Email")) {
						emailWatcher.add(watcher);
					} else {
						watchers.add(watcher);
					}
				}
				watchers.addAll(emailWatcher);
				
				for (String watcher : watchers) {
					boolean skipInsert = false;
					Map<String, String> m = new HashMap<String, String>();
					arr = watcher.split("\\/");
					
					if (!"Email".equals(arr[1])){
						project.setPrjDivision(arr[0]);
						
						if (arr.length > 1){
							project.setPrjUserId(arr[1]);
						} else{
							project.setPrjUserId("");
						}
						
						project.setPrjEmail("");

						m.put("division", project.getPrjDivision());
						m.put("userId", project.getPrjUserId());
						divisionList.add(m);
					} else {
						project.setPrjDivision("");
						project.setPrjUserId("");
						project.setPrjEmail(arr[0]);
						
						if (projectMapper.existsWatcherByEmail(project) > 0) {
							skipInsert = true;
						} else {
							m.put("email", project.getPrjEmail());
							emailList.add(m);
						}
					}

					if (!skipInsert) {
						List<Project> watcherList = projectMapper.selectWatchersCheck(project);
						if (CollectionUtils.isEmpty(watcherList)) {
							projectMapper.insertProjectWatcher(project);
						}
					}
				}
				
				project.setDivisionList(divisionList);
				project.setEmailList(emailList);
				
				projectMapper.deleteProjectWatcher(project);
			}
			
			{
				projectMapper.copyProjectAddList(project);
			}
			
			//나머지 프로젝트 마스터 테이블 카피
			// Identification 관련 정보만 Copy한다.
			// upload한 파일이 있는 경우는 파일 순번을 새롭게 취득하여 재등록한다. 물리파일은 복사하지 않고 공유한다.
			project.setPrjId(oldId);
			Project orgBean = projectMapper.selectProjectMaster2(oldId);
			project.setPrjId(prjId);
			
			{
				Project newBean = new Project();
				newBean.setPrjId(prjId);
				newBean.setModifier(newBean.getLoginUserName());
				
				if (!isEmpty(orgBean.getIdentificationStatus())) {
					newBean.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
				}
				
				newBean.setIdentificationSubStatusPartner(orgBean.getIdentificationSubStatusPartner());
				newBean.setIdentificationSubStatusDep(orgBean.getIdentificationSubStatusDep());
				newBean.setIdentificationSubStatusSrc(orgBean.getIdentificationSubStatusSrc());
				newBean.setIdentificationSubStatusBin(orgBean.getIdentificationSubStatusBin());
				newBean.setIdentificationSubStatusAndroid(orgBean.getIdentificationSubStatusAndroid());
				newBean.setIdentificationSubStatusBat(orgBean.getIdentificationSubStatusBat());
				
				// distribute target이 변경된 경우, 마스터 카테고리는 복사하지 않는다.
				if (!CoConstDef.CD_DTL_DISTRIBUTE_NA.equals(project.getDistributeTarget()) 
						&& avoidNull(project.getDistributeTarget()).equals(orgBean.getDistributeTarget())) {
					newBean.setDistributeMasterCategory(orgBean.getDistributeMasterCategory());
					newBean.setDistributeName(orgBean.getDistributeName());
					newBean.setDistributeSoftwareType(orgBean.getDistributeSoftwareType());
				}
				
				if (!isEmpty(orgBean.getIdentificationCsvFileId())) {
					project.setCopyIdentificationCsvFileId(orgBean.getIdentificationCsvFileId());
					newBean.setIdentificationCsvFileId(fileService.copyPhysicalFile(orgBean.getIdentificationCsvFileId(), null, true));
					if (!isEmpty(newBean.getIdentificationCsvFileId())) {
						project.setIdentificationCsvFileId(newBean.getIdentificationCsvFileId());
					}
				}
				
				if (!isEmpty(orgBean.getSrcCsvFileId())) {
					newBean.setSrcCsvFileId(fileService.copyPhysicalFile(orgBean.getSrcCsvFileId(), null, true));
				}
				
				if (!isEmpty(orgBean.getDepCsvFileId())) {
					newBean.setDepCsvFileId(fileService.copyPhysicalFile(orgBean.getDepCsvFileId(), null, true));
				}

				if (!isEmpty(orgBean.getBinCsvFileId())) {
					newBean.setBinCsvFileId(fileService.copyPhysicalFile(orgBean.getBinCsvFileId(), null, true));
				}
				
				if (!isEmpty(orgBean.getSrcAndroidCsvFileId())) {
					newBean.setSrcAndroidCsvFileId(fileService.copyPhysicalFile(orgBean.getSrcAndroidCsvFileId(), null, true));
				}
				
				if (!isEmpty(orgBean.getSrcAndroidNoticeFileId())) {
					newBean.setSrcAndroidNoticeFileId(fileService.copyPhysicalFile(orgBean.getSrcAndroidNoticeFileId(), null, true));
				}
				
				if (!isEmpty(orgBean.getSrcAndroidResultFileId())) {
					newBean.setSrcAndroidResultFileId(fileService.copyFileInfo(orgBean.getSrcAndroidResultFileId()));
				}
				
				// copy 시 distributeName 은 복사 되지 않도록 플래그 추가
				newBean.setCopyFlag(CoConstDef.FLAG_YES);
				
				if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(avoidNull(orgBean.getNoticeType()))) {
					newBean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID);
				}
				
				projectMapper.updateProjectMaster(newBean);
			}
		} else {
			boolean isNew = isEmpty(project.getPrjId());
			
			// 신규 프로젝트 생성시, Android model  의 경우, 3rd, src, bin Tab을  N/A 처리한다.
			if (isNew && "A".equals(CoCodeManager.getCodeExpString(CoConstDef.CD_DISTRIBUTION_TYPE, project.getDistributionType())) ) {
				 project.setIdentificationSubStatusPartner(CoConstDef.FLAG_NO);
				 project.setIdentificationSubStatusSrc(CoConstDef.FLAG_NO);
				 project.setIdentificationSubStatusBin(CoConstDef.FLAG_NO);
				 project.setIdentificationSubStatusBat(CoConstDef.FLAG_NO);
			}
			
			// admin이 아니라면 creator를 변경하지 않는다.
			if (!CommonFunction.isAdmin()) {
				project.setCreator(null);
			}
			
			project.setPublicYn(avoidNull(project.getPublicYn(), CoConstDef.FLAG_YES));
			project.setSecMailYn(avoidNull(project.getSecMailYn(), CoConstDef.FLAG_YES));
			if(project.getSecMailYn().equals("Y")) {
				project.setSecMailDesc("");
			} else {
				project.setSecMailDesc(avoidNull(project.getSecMailDesc()));
			}
			project.setSecPerson(avoidNull(project.getSecPerson()));
			// if complete value equals 'Y', set
			if (!isNew) {
				final Project prjBean = projectMapper.selectProjectMaster(project.getPrjId());
				
				if (prjBean != null) {
					if (CoConstDef.FLAG_YES.equals(prjBean.getCompleteYn())) {
						project.setCompleteYn(CoConstDef.FLAG_YES);
					}
				}
			}
			// project master
			projectMapper.insertProjectMaster(project);
			
			OssNotice noticeParam = new OssNotice();
			noticeParam.setPrjId(project.getPrjId());
			noticeParam.setNoticeType(avoidNull(project.getNoticeType(), CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL));
			
			if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(project.getNoticeType())) {
				noticeParam.setNoticeTypeEtc(project.getNoticeTypeEtc());
			}
			
			projectMapper.makeOssNotice(noticeParam);

			// delete model, watcher
			projectMapper.deleteProjectModel(project);

			// project model insert
			if (project.getModelList().size() > 0) {
				for (int i = 0; i < project.getModelList().size(); i++) {
					project.getModelList().get(i).setPrjId(project.getPrjId());
					projectMapper.insertProjectModel(project.getModelList().get(i));
				}
			}
			
			Project result = projectMapper.getProjectBasicInfo(project);
			
			if ("CONF".equals(result.getVerificationStatus()) 
					&& isEmpty(result.getDistributionStatus())
					&& CoConstDef.CD_DTL_DISTRIBUTE_NA.equals(project.getDistributeTarget())) {
				projectMapper.updateProjectDistributionStatus(project.getPrjId(), CoConstDef.CD_DTL_DISTRIBUTE_NA);
			} else if ("CONF".equals(result.getVerificationStatus()) 
					&& CoConstDef.CD_DTL_DISTRIBUTE_NA.equals(result.getDistributionStatus())
					&& !CoConstDef.CD_DTL_DISTRIBUTE_NA.equals(project.getDistributeTarget())) {
				String distributionType = codeMapper.getCodeDetail(CoConstDef.CD_DISTRIBUTION_TYPE, result.getDistributionType()).getCdDtlExp();
				if ("T".equalsIgnoreCase(avoidNull(distributionType))
						|| (CoConstDef.FLAG_NO.equalsIgnoreCase(avoidNull(distributionType)) && verificationService.checkNetworkServer(result.getPrjId()))) {
					projectMapper.updateProjectDistributionStatus(project.getPrjId(), CoConstDef.CD_DTL_DISTRIBUTE_NA);
				} else {
					projectMapper.updateProjectDistributionStatus(project.getPrjId(), null);
				}
			}
			
			if (isNew) {
				// project watcher insert
				ArrayList<Map<String, String>> divisionList = new ArrayList<Map<String, String>>();
				ArrayList<Map<String, String>> emailList = new ArrayList<Map<String, String>>();

				if (project.getWatchers()!= null) {
					String[] arr;
					
					List<String> watchers = new ArrayList<>();
					List<String> emailWatcher = new ArrayList<>();
					
					for (String watcher : project.getWatchers()) {
						if (watcher.endsWith("Email")) {
							emailWatcher.add(watcher);
						} else {
							watchers.add(watcher);
						}
					}
					watchers.addAll(emailWatcher);
					
					for (String watcher : watchers) {
						boolean skipInsert = false;
						Map<String, String> m = new HashMap<String, String>();
						arr = watcher.split("\\/");
						
						if (!"Email".equals(arr[1])){
							project.setPrjDivision(arr[0]);
							
							if (arr.length > 1){
								project.setPrjUserId(arr[1]);
							} else{
								project.setPrjUserId("");
							}
							
							project.setPrjEmail("");

							m.put("division", project.getPrjDivision());
							m.put("userId", project.getPrjUserId());
							divisionList.add(m);
						} else {
							project.setPrjDivision("");
							project.setPrjUserId("");
							project.setPrjEmail(arr[0]);
							
							if (projectMapper.existsWatcherByEmail(project) > 0) {
								skipInsert = true;
							} else {
								m.put("email", project.getPrjEmail());
								emailList.add(m);
							}
						}

						if (!skipInsert) {
							List<Project> watcherList = projectMapper.selectWatchersCheck(project);
							if (CollectionUtils.isEmpty(watcherList)) {
								projectMapper.insertProjectWatcher(project);
							}
						}
					}
				}
				
				project.setDivisionList(divisionList);
				project.setEmailList(emailList);
				
				projectMapper.deleteProjectWatcher(project);
			}
		}
	}

	@Override
	public void copyOssComponentList(Project project, boolean isBom) {
		String copyPrjId = project.getCopyPrjId();
		String prjId = project.getPrjId();
		project.setOldId(copyPrjId);
		
		List<ProjectIdentification> ossComponents = projectMapper.selectOssComponentsList(project);
		
		final List<ProjectIdentification> insertOssComponentList = new ArrayList<>();
		final List<OssComponentsLicense> insertOssComponentLicenseList = new ArrayList<>();
		Map<String, List<OssComponentsLicense>> refComponentIdLicenseMap = new HashMap<>();
		List<String> ossComponentsIdList = new ArrayList<>();
		int ossComponentIdx = 1;
		
		Map<String, Vulnerability> securityDataMap = new HashMap<>();
		Map<String, String> fileSeqMap = new HashMap<>();
		
		if (!isBom && !isEmpty(project.getCopyIdentificationCsvFileId()) && !isEmpty(project.getIdentificationCsvFileId())) {
			fileSeqMap = copyProjectFileList(copyPrjId, prjId, project.getCopyIdentificationCsvFileId(), project.getIdentificationCsvFileId());
		}
		
		for (ProjectIdentification ossBean : ossComponents) {
			ossBean.setReferenceId(prjId);
			ossBean.setReportFileId(null);
			ossBean.setComponentIdx(Integer.toString(ossComponentIdx++));
			ossBean.setCopyrightText(ossBean.getCopyright());
			if (!isBom) {
				ossBean.setRefLoadedVal(fileSeqMap.get(ossBean.getRefLoadedVal()));
			}
			ossComponentsIdList.add(ossBean.getComponentId());
			insertOssComponentList.add(ossBean);
		}
		
		if (isBom) {
			ProjectIdentification identification = new ProjectIdentification();
			identification.setReferenceId(copyPrjId);
			identification.setReferenceDiv(project.getReferenceDiv());
			identification.setStandardScore(Float.valueOf(String.valueOf(CoCodeManager.getCodeExpString(CoConstDef.CD_VULNERABILITY_MAILING_SCORE, CoConstDef.CD_VULNERABILITY_MAILING_SCORE_STANDARD))));
			
			List<Vulnerability> securityDataList = projectMapper.selectMaxScoreSecurityListForProject(identification);
			if (CollectionUtils.isNotEmpty(securityDataList)) {
				securityDataMap = securityDataList.stream()
								        .collect(Collectors.toMap(
								            v -> (v.getOssName() + "_" + avoidNull(v.getOssVersion())).toUpperCase(),
								            v -> v,
								            (existing, replacement) -> {
								            	double score1 = !isEmpty(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
								                double score2 = (replacement.getCvssScore() != null) ? Double.parseDouble(String.valueOf(replacement.getCvssScore())) : 0.0;
								                return score1 >= score2 ? existing : replacement;
								            }
								        ));
				
				List<OssComponents> osvVulnerabilityDataList = osvDataService.getSecurityVulnerabilityList(null, identification, prjId, 1, false);
	            if (CollectionUtils.isNotEmpty(osvVulnerabilityDataList)) {
	                for (OssComponents osvComp : osvVulnerabilityDataList) {
	                    if ("Fixed".equalsIgnoreCase(osvComp.getVulnerabilityResolution())) {
	                        continue;
	                    }
	                    
	                    String mapKey = (osvComp.getOssName() + "_" + avoidNull(osvComp.getOssVersion())).toUpperCase();
	                    
	                    Vulnerability osvVuln = new Vulnerability();
	                    osvVuln.setOssName(osvComp.getOssName());
	                    osvVuln.setOssVersion(osvComp.getOssVersion());
	                    osvVuln.setVersion(osvComp.getOssVersion());
	                    osvVuln.setCveId(osvComp.getCveId());
	                    osvVuln.setCvssScore(osvComp.getCvssScore());
	                    osvVuln.setVulnerabilityResolution(osvComp.getVulnerabilityResolution());
	                    
	                    if (securityDataMap.containsKey(mapKey)) {
	                        Vulnerability existing = securityDataMap.get(mapKey);
	                        double score1 = CommonFunction.isBigDecimal(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
	                        double score2 = CommonFunction.isBigDecimal(osvVuln.getCvssScore()) ? Double.parseDouble(String.valueOf(osvVuln.getCvssScore())) : 0.0;
	                        
	                        if (score2 > score1) {
	                            securityDataMap.put(mapKey, osvVuln);
	                        }
	                    } else {
	                        securityDataMap.put(mapKey, osvVuln);
	                    }
	                }
	            }
			}
		}
		
		OssComponents param = new OssComponents();
		param.setOssComponentsIdList(ossComponentsIdList);
		List<OssComponentsLicense> ossComponentsIdLicenseList = projectMapper.selectOssComponentsIdLicenseList(param);
		ossComponentsIdLicenseList.forEach(ocl -> {
			String key = ocl.getComponentId();
			List<OssComponentsLicense> refComponentIdLicenses = null;
			if (refComponentIdLicenseMap.containsKey(key)) {
				refComponentIdLicenses = refComponentIdLicenseMap.get(ocl.getComponentId());
			} else {
				refComponentIdLicenses = new ArrayList<>();
			}
			refComponentIdLicenses.add(ocl);
			refComponentIdLicenseMap.put(key, refComponentIdLicenses);
		});
		
		for (ProjectIdentification bean : insertOssComponentList) {
			if (refComponentIdLicenseMap.containsKey(bean.getComponentId())) {
				bean.setOssComponentsLicenseList(refComponentIdLicenseMap.get(bean.getComponentId()));
			}
		}
		
		if (!insertOssComponentList.isEmpty()) {
            try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
                ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
                PartnerMapper parMapper = sqlSession.getMapper(PartnerMapper.class);
                ossComponentIdx = 1;
                
                int saveCnt = 0;
                for (ProjectIdentification bean : insertOssComponentList) {
                	if (isBom) {
                		bean.setComponentIdx(Integer.toString(ossComponentIdx++));                		
                		mapper.registBomComponents(bean);
                	} else {
                		mapper.insertSrcOssList(bean);
                	}
                    if (saveCnt++ == 1000) {
                        sqlSession.flushStatements();
                        saveCnt = 0;
                    }
                }
                
                if (saveCnt > 0) {
                    sqlSession.flushStatements();
                }
                insertOssComponentLicenseList.addAll(getInsertOssComponentLicenseList(insertOssComponentList));
                
                saveCnt = 0;
                for (OssComponentsLicense bean : insertOssComponentLicenseList) {
                    mapper.registComponentLicense(bean);
                    if (saveCnt++ == 1000) {
                        sqlSession.flushStatements();
                        saveCnt = 0;
                    }
                }
                if (saveCnt > 0) {
                    sqlSession.flushStatements();
                }
                
                if (!isBom) {
        			List<PartnerMaster> partnerList = partnerMapper.selectThirdPartyMapList(copyPrjId);
                    if (CollectionUtils.isNotEmpty(partnerList)) {
                    	final List<PartnerMaster> insertPartnerMapList = new ArrayList<>();
                    	Map<String, Integer> countMap = new HashMap<>();
                    	
                    	List<PartnerMaster> partnerCountList = partnerMapper.selectPartnerComponentCount(prjId, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
                    	for (PartnerMaster bean : partnerCountList) {
                            Integer componentCount = Integer.parseInt(bean.getComponentCount());
                            countMap.put(bean.getPartnerId(), componentCount);
                        }
                    	
                    	saveCnt = 0;
                    	for (PartnerMaster bean : insertPartnerMapList) {
        					bean.setPrjId(prjId);
        					bean.setComponentCount(String.valueOf(countMap.getOrDefault(bean.getPartnerId(), 0)));
        					
        					parMapper.insertPartnerMapList(bean);
    	                    if (saveCnt++ == 1000) {
    	                        sqlSession.flushStatements();
    	                        saveCnt = 0;
    	                    }
    	                }
        				
    	                if (saveCnt > 0) {
    	                    sqlSession.flushStatements();
    	                }
        				
        				insertPartnerMapList.clear();
        			}
        		}
                
                sqlSession.commit();
            }
            
            insertOssComponentList.clear();
            insertOssComponentLicenseList.clear();
            refComponentIdLicenseMap.clear();
            ossComponentsIdList.clear();
        }
		
		if (MapUtils.isNotEmpty(securityDataMap)) {
            String securityComment = "<p><strong>Added vulnerabilities from Identification</strong>";
            for (String key : securityDataMap.keySet()) {
            	Vulnerability vuln = securityDataMap.get(key);
                securityComment += "<br />" + vuln.getOssName() + " (" + avoidNull(vuln.getOssVersion(), "N/A") + ")";
            }
            if (!isEmpty(securityComment)) {
                securityComment += "</p>";
                
                CommentsHistory commHisBean = new CommentsHistory();
                commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_SECURITY_HIS);
                commHisBean.setReferenceId(prjId);
                commHisBean.setContents(securityComment);
                
                commentService.registComment(commHisBean, false);
            }
        }
	}
	
	private Map<String, String> copyProjectFileList(String sourcePrjId, String targetPrjId, String sourceIdentificationCsvFileId, String targetIdentificationCsvFileId) {
		Map<String, String> fileSeqMap = new HashMap<>();
		List<Project> sourceProjectFileList = projectMapper.selectProjectFileListForCopy(sourcePrjId, sourceIdentificationCsvFileId);
		List<T2File> sourceFileList = fileService.getFileInfoList(sourceIdentificationCsvFileId);
		List<T2File> targetFileList = fileService.getFileInfoList(targetIdentificationCsvFileId);
		
		if (CollectionUtils.isNotEmpty(sourceProjectFileList) && CollectionUtils.isNotEmpty(sourceFileList) && CollectionUtils.isNotEmpty(targetFileList)) {
			sourceProjectFileList.sort(Comparator.comparingLong(p -> Long.parseLong(p.getIdentificationCsvFileSeq())));
			
			for (int i = 0; i < sourceFileList.size(); i++) {
			    fileSeqMap.put(sourceFileList.get(i).getFileSeq(), targetFileList.get(i).getFileSeq());
			}
			
			for (Project source : sourceProjectFileList) {
			    Project target = new Project();

			    target.setPrjId(targetPrjId);
			    target.setReferenceDiv(source.getReferenceDiv());
			    target.setIdentificationCsvFileSeq(fileSeqMap.get(source.getIdentificationCsvFileSeq()));
			    target.setIdentificationCsvFileId(targetIdentificationCsvFileId);
			    target.setComponentCount(source.getComponentCount());

			    projectMapper.insertFileAddList(target);
			}
		}
		
		return fileSeqMap;
	}
	
	@Transactional
	@Override
	@CacheEvict(value="autocompleteProjectCache", allEntries=true)
	public void deleteProject(Project project) {
		if (projectMapper.checkProjectDistributeHis(project) > 0) {
			projectMapper.deleteProjectDistributeHis(project);
		}
		projectMapper.deleteProjectModel(project);
		projectMapper.deleteProjectWatcher(project);
		projectMapper.deleteStatisticsMostUsedInfo(project);
		projectMapper.deleteAddList(project);
		projectMapper.deleteOssNotice(project.getPrjId());
		projectMapper.resetOssComponentsAndLicense(project.getPrjId(), null);
		projectMapper.deleteProjectMaster(project);
	}
	
	@Override
	@Transactional
	public void deleteProjectRefFiles(Project projectInfo) {
		// delete identification files
		deleteFiles(projectInfo.getCsvFile(), null);
		deleteFiles(projectInfo.getAndroidCsvFile(), null);
		deleteFiles(projectInfo.getAndroidNoticeFile(), null);
		deleteFiles(projectInfo.getAndroidResultFile(), null);
		deleteFiles(projectInfo.getBinCsvFile(), null);
		deleteFiles(projectInfo.getBinBinaryFile(), null);
	}
	
	private void deleteFiles(List<T2File> list, String flag) {
		if(list != null) {
			for(T2File fileInfo : list) {
				projectMapper.updateDeleteYNByFileSeq(fileInfo);
				projectMapper.deleteFileBySeq(fileInfo);
				fileService.deletePhysicalFile(fileInfo, flag);
			}
		}
	}

	@Override
	public Map<String, Object> getOssIdLicenses(ProjectIdentification identification) {
		HashMap<String, Object> map = new HashMap<String, Object>();

		try {
			ProjectIdentification prjOssMaster = projectMapper.getOssId(identification);
			List<ProjectIdentification> Licenselist = projectMapper.getLicenses(prjOssMaster);
			
			if (Licenselist.size() != 0){
				//excludeYn 체크해주기
				Licenselist = CommonFunction.makeLicenseExcludeYn(Licenselist);
				// multi/dual license인 경우 연산식 표기로 변경
				prjOssMaster.setLicenseName(CommonFunction.makeLicenseExpressionIdentify(Licenselist, ","));
			}
			
			map.put("prjOssMaster", prjOssMaster);
			map.put("prjLicense", Licenselist);
		} catch (Exception e) {
			log.error(e.getMessage());
		}

		return map;
	}
	
	@Override
	public void updateSubStatus(Project project) {
		projectMapper.updateProjectSubStatus(project);

//		ProjectIdentification components = new ProjectIdentification();
//		components.setReferenceId(project.getPrjId());
//		components.setReferenceDiv(project.getReferenceDiv());
//		
//		List<OssComponents> componentsLicense = projectMapper.selectComponentId(components);
//		
//		for (OssComponents oc : componentsLicense) {
//			projectMapper.deleteOssComponentsLicense(oc);
//		}
//		
//		projectMapper.deleteOssComponents(components);
		projectMapper.resetOssComponentsAndLicense(project.getPrjId(), project.getReferenceDiv());
	}
	
	@SuppressWarnings("unchecked")
	@Override
	@Transactional
	public void registComponentsThird(String prjId, String identificationSubStatusPartner, List<OssComponents> ossComponentsList, List<PartnerMaster> thirdPartyList, boolean shouldReset) {
		// 프로젝트 정보를 취득
		Project prjBasicInfo = projectMapper.selectProjectMaster(prjId);
		
		// 프로젝트 상태 정보 변경
		{
			Project projectSubStatus = new Project();
			projectSubStatus.setPrjId(prjId);
			projectSubStatus.setIdentificationSubStatusPartner((ossComponentsList.isEmpty() && thirdPartyList.isEmpty()) ? "X" : CoConstDef.FLAG_YES);
			
			// 최초 저장시에만 상태 변경
			// row count가 0이어도 사용자가 한번이라도 저장하면 progress 상태로 인지되어야함
			if (isEmpty(prjBasicInfo.getIdentificationStatus())) {
				projectSubStatus.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
			}
			
			projectSubStatus.setModifier(projectSubStatus.getLoginUserName());
			projectMapper.updateProjectMaster(projectSubStatus);
		}
		
		ossComponentsList = convertOssNickName3rd(ossComponentsList);
		
		OssComponents compParam = new OssComponents();
		compParam.setReferenceId(prjId);
		Map<String, ProjectIdentification> orgOssMap = new HashMap<>();
		
		// 기존 등록 oss 정보 취득
		{
			Map<String, Object> _map = getIdentificationThird(compParam);
			List<ProjectIdentification> rows = (List<ProjectIdentification>) _map.get("rows");
			
			if (rows != null) {
				for (ProjectIdentification bean : rows) {
					orgOssMap.put(bean.getComponentId(), bean);
				}
			}
		}
		
		List<OssComponents> updateList = new ArrayList<>();
		List<OssComponents> insertFromPrjList = new ArrayList<>();
		List<ProjectIdentification> insertOssComponentList = new ArrayList<>();
		
		List<String> refComponentIdList = new ArrayList<>();
		Map<String, ProjectIdentification> refOssComponentsMap = new HashMap<>();
		Map<String, List<OssComponentsLicense>> refComponentIdLicenseMap = new HashMap<>();
		final List<OssComponentsLicense> insertOssComponentLicenseList = new ArrayList<>();
		List<String> deleteList = new ArrayList<>();
		
		// 순서대로 등록 1) update, 2) delete, 3)insert from project , 4) insert from 3rd 
		for (OssComponents bean : ossComponentsList) {
			// 기존에 등록되어 있는 경우는 update
			if (orgOssMap.containsKey(avoidNull(bean.getComponentId()))) {
				// exclude 여부만 사용
				updateList.add(bean);
				deleteList.add(bean.getComponentId());
			} else {
				refComponentIdList.add(bean.getRefComponentId());
				insertFromPrjList.add(bean);
			}
		}
		
		if (!refComponentIdList.isEmpty()) {
			OssComponents param = new OssComponents();
			param.setOssComponentsIdList(refComponentIdList);
			List<ProjectIdentification> refOssComponentList = projectMapper.selectOssComponentsThirdCopy(param);
			refOssComponentList.forEach(oc -> {
				refOssComponentsMap.put(oc.getComponentId(), oc);
			});
			
			List<OssComponentsLicense> refComponentIdLicenseList = projectMapper.selectOssComponentsIdLicenseList(param);
			refComponentIdLicenseList.forEach(ocl -> {
				String key = ocl.getComponentId();
				List<OssComponentsLicense> refComponentIdLicenses = null;
				if (refComponentIdLicenseMap.containsKey(key)) {
					refComponentIdLicenses = refComponentIdLicenseMap.get(ocl.getComponentId());
				} else {
					refComponentIdLicenses = new ArrayList<>();
				}
				refComponentIdLicenses.add(ocl);
				refComponentIdLicenseMap.put(key, refComponentIdLicenses);
			});
		}
		
		if (!CollectionUtils.isEmpty(insertFromPrjList)) {
			for (OssComponents bean : insertFromPrjList) {
				if (refOssComponentsMap.containsKey(bean.getRefComponentId())) {
					ProjectIdentification pi = refOssComponentsMap.get(bean.getRefComponentId());
					pi.setOssName(bean.getOssName());
					pi.setReferenceId(prjId);
					pi.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
					pi.setExcludeYn(bean.getExcludeYn());
					pi.setRefPartnerId(bean.getRefPartnerId());
					pi.setRefPrjId(bean.getRefPrjId());
					pi.setRefLoadedVal(bean.getRefLoadedVal());
					insertOssComponentList.add(pi);
					
					if (refComponentIdLicenseMap.containsKey(bean.getRefComponentId())) {
						pi.setOssComponentsLicenseList(refComponentIdLicenseMap.get(bean.getRefComponentId()));
					}
				}
			}
		}
		
		Map<String, PartnerMaster> thirdPartyMap = new HashMap<>();
		
		// 기존 등록 3rd Map 정보 취득
		{
			Map<String, Object> _map = getThirdPartyMap(prjId);
			
			if (_map != null) {
				for (PartnerMaster bean : (List<PartnerMaster>) _map.get("rows")) {
					thirdPartyMap.put(bean.getPartnerId(), bean);
				}
			}
		}
		
		List<PartnerMaster> thirdPartyInsertList = new ArrayList<>();
		for (PartnerMaster bean : thirdPartyList) {
		    String partnerId = avoidNull(bean.getPartnerId(), "").trim();
		    if (!isEmpty(partnerId)) {
		    	thirdPartyInsertList.add(bean);
		    }
		}

		registOssComponentsThird(prjId, prjBasicInfo, updateList, deleteList, insertOssComponentList, insertOssComponentLicenseList, thirdPartyInsertList);
	}

	private void registOssComponentsThird(String prjId, Project prjBasicInfo, List<OssComponents> updateList, List<String> deleteList, List<ProjectIdentification> insertOssComponentList, List<OssComponentsLicense> insertOssComponentLicenseList, List<PartnerMaster> thirdPartyInsertList) {
		try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
			ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
			PartnerMapper pMapper = sqlSession.getMapper(PartnerMapper.class);
			
			int cnt = 0;
			// =====================================================
	        // 1. Update existing OSS components
	        // =====================================================
			for (OssComponents bean : updateList) {
				mapper.updatePartnerOssList(bean);
				if (cnt++ == 1000) {
					sqlSession.flushStatements();
					cnt = 0;
				}
			}
			if (cnt > 0) {
                sqlSession.flushStatements();
            }
			
			// =====================================================
	        // 2. Delete removed OSS components and licenses
	        // =====================================================
			OssComponents param = new OssComponents();
			param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
			param.setReferenceId(prjId);
			param.setOssComponentsIdList(deleteList);
			List<String> deleteComponentIds = mapper.getDeleteOssComponentsLicenseIds(param);
			param.setOssComponentsIdList(deleteComponentIds);
			
			if (deleteComponentIds.size() > 0){
				mapper.deleteOssComponentsLicenseWithIds(param);
				mapper.deleteOssComponentsWithIds2(param);
				sqlSession.flushStatements();
			}
			
			// =====================================================
	        // 3. Insert new OSS components
	        // =====================================================
			cnt = 0;
			if (!CollectionUtils.isEmpty(insertOssComponentList)) {
				prjBasicInfo.setReferenceId(prjId);
				prjBasicInfo.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
				int ossComponentIdx = mapper.selectOssComponentMaxIdx(prjBasicInfo);
				
				for (ProjectIdentification bean : insertOssComponentList) {
					bean.setComponentIdx(String.valueOf(ossComponentIdx++));
					mapper.insertSrcOssList(bean);
					if (cnt++ == 1000) {
						sqlSession.flushStatements();
						cnt = 0;
					}
				}
				if (cnt > 0) {
	                sqlSession.flushStatements();
	            }
				insertOssComponentLicenseList.addAll(getInsertOssComponentLicenseList(insertOssComponentList));
			}
			
			// =====================================================
	        // 4. Insert OSS component licenses
	        // =====================================================
			cnt = 0;
            for (OssComponentsLicense bean : insertOssComponentLicenseList) {
                mapper.registComponentLicense(bean);
                if (cnt++ == 1000) {
                    sqlSession.flushStatements();
                    cnt = 0;
                }
            }
            if (cnt > 0) {
                sqlSession.flushStatements();
            }
            
            // =====================================================
            // 5. Rebuild PROJECT_PARTNER_MAP
            // =====================================================
            
            // Remove all existing partner mappings for the project
            pMapper.deletePartnerMapByPrjId(prjId);

            sqlSession.flushStatements();
            
            // Retrieve the actual component count per partner
            // based on the latest OSS_COMPONENTS data
            Map<String, Integer> countMap = new HashMap<>();
            List<PartnerMaster> partnerCountList = pMapper.selectPartnerComponentCount(prjId, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
            
            // Recreate PROJECT_PARTNER_MAP using the partner
            // information received from the client.
            // Component counts are calculated from the database
            // to ensure consistency with OSS_COMPONENTS.
            for (PartnerMaster bean : partnerCountList) {
                String partnerId = bean.getPartnerId();
                Integer componentCount = Integer.parseInt(bean.getComponentCount());
                countMap.put(partnerId, componentCount);
            }
            
			cnt = 0;
			for (PartnerMaster bean : thirdPartyInsertList) {
				bean.setPrjId(prjId);
				bean.setComponentCount(String.valueOf(countMap.getOrDefault(bean.getPartnerId(), 0)));
			    
				pMapper.insertPartnerMapList(bean);
				if (cnt++ == 1000) {
					sqlSession.flushStatements();
					cnt = 0;
				}
			}
			if (cnt > 0) {
                sqlSession.flushStatements();
            }
			
			sqlSession.commit();
		}
		
		updateList.clear();
		insertOssComponentList.clear();
		insertOssComponentLicenseList.clear();
		thirdPartyInsertList.clear();
	}

	private List<OssComponents> convertOssNickName3rd(List<OssComponents> ossComponents) {
		List<String> ossCheckParam = new ArrayList<>();
		List<OssMaster> ossNickNameList = null;
		Map<String, OssMaster> ossNickNameConvertMap = new HashMap<>();
		
		for (OssComponents bean : ossComponents) {
			String _ossName = avoidNull(bean.getOssName()).trim();
			
			if (!isEmpty(_ossName) && !"-".equals(_ossName) && !ossCheckParam.contains(_ossName)) {
				ossCheckParam.add(_ossName);
			}
		}
		
		if (!ossCheckParam.isEmpty()) {
			OssMaster param = new OssMaster();
			param.setOssNames(ossCheckParam.toArray(new String[ossCheckParam.size()]));
			ossNickNameList = projectMapper.checkOssNickName(param);
			
			if (ossNickNameList != null) {
				for (OssMaster bean : ossNickNameList) {
					ossNickNameConvertMap.put(bean.getOssNickname().toUpperCase(), bean);
				}
			}
		}

		for (OssComponents bean : ossComponents) {
			if (ossNickNameConvertMap.containsKey(avoidNull(bean.getOssName()).trim().toUpperCase())) {
				bean.setOssName(ossNickNameConvertMap.get(avoidNull(bean.getOssName()).trim().toUpperCase()).getOssName());
			}
			
			// license nickname 체크
			if (!avoidNull(bean.getLicenseName()).contains(",")) {
				String _licenseName = avoidNull(bean.getLicenseName()).trim();
				
				if (CoCodeManager.LICENSE_INFO_UPPER.containsKey(_licenseName.toUpperCase())) {
					LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_UPPER.get(_licenseName.toUpperCase());
					
					if (licenseMaster.getLicenseNicknameList() != null && !licenseMaster.getLicenseNicknameList().isEmpty()) {
						for (String s : licenseMaster.getLicenseNicknameList()) {
							if (_licenseName.equalsIgnoreCase(s)) {
								bean.setLicenseName(avoidNull(licenseMaster.getShortIdentifier(), licenseMaster.getLicenseNameTemp()));
								
								break;
							}
						}
					}
				}
			}
		}
		
		return ossComponents;
	}
	
	/* 
	 * 프로젝트 데이터 (Name, Version) 중복 체크
	 */
	@Override
	public boolean existProjectData(Project project) {
		int result = projectMapper.selectDuplicatedProject(project);
		return result > 0 ? true : false;
	}
	
	@Override
	public void registDepOss(List<ProjectIdentification> ossComponent,	List<List<ProjectIdentification>> ossComponentLicense, Project project) {
		registSrcOss(ossComponent, ossComponentLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_DEP, false);
	}

	@Override
	public void registDepOss(List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, Project project, boolean isUploadProcess) {
		registSrcOss(ossComponent, ossComponentLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_DEP, isUploadProcess);
	}
	
	@Override
	public void registSrcOss(List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, Project project) {
		registSrcOss(ossComponent, ossComponentLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_SRC);
	}
	
	@Override
	public void registSrcOss(List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, Project project, String refDiv) {
		registSrcOss(ossComponent, ossComponentLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_SRC, false);
	}

	@Override
	public void registBinOss(List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, Project project) {
		registSrcOss(ossComponent, ossComponentLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_BIN, false);
	}


	@Override
	@Transactional
	public void registSrcOss(List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, Project project, String refDiv, boolean isUploadProcess) {
		// 한건도 없을시 프로젝트 마스터 SRC 사용가능여부가 N이면 N 그외 null
		if (ossComponent.size()==0){
			Project projectSubStatus = new Project();
			projectSubStatus.setPrjId(project.getPrjId());
			
			if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(refDiv)) {
				if (!StringUtil.isEmpty(project.getIdentificationSubStatusSrc())){
					projectSubStatus.setIdentificationSubStatusSrc(project.getIdentificationSubStatusSrc());
				} else {
					projectSubStatus.setIdentificationSubStatusSrc("X");
				}
			} else if (CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(refDiv)) {
				if (!StringUtil.isEmpty(project.getIdentificationSubStatusBin())){
					projectSubStatus.setIdentificationSubStatusBin(project.getIdentificationSubStatusBin());
				} else {
					projectSubStatus.setIdentificationSubStatusBin("X");
				}
			} else {
				if (!StringUtil.isEmpty(project.getIdentificationSubStatusAndroid())){
					projectSubStatus.setIdentificationSubStatusAndroid(project.getIdentificationSubStatusAndroid());
				} else {
					projectSubStatus.setIdentificationSubStatusAndroid("X");
				}
			}

			projectSubStatus.setModifier(projectSubStatus.getLoginUserName());
			
			projectSubStatus.setReferenceDiv(refDiv);
			projectMapper.updateProjectMaster(projectSubStatus);
		} else {
			if (CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(refDiv)) {
				project.setIdentificationSubStatusDep(CoConstDef.FLAG_YES);
			} else if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(refDiv)) {
				project.setIdentificationSubStatusSrc(CoConstDef.FLAG_YES);
			} else if (CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(refDiv)) {
				project.setIdentificationSubStatusBin(CoConstDef.FLAG_YES);
			} else {
				project.setIdentificationSubStatusAndroid(CoConstDef.FLAG_YES);
			}
		}
		
		ossComponent = convertOssNickName(ossComponent);
		ossComponentLicense = convertLicenseNickName(ossComponentLicense);
		String refId = project.getReferenceId();
		List<Project> prjAddList = Optional.ofNullable(project.getPrjAddList()).orElseGet(ArrayList::new);
		
		final int maxRetry = 3;
		for (int retry = 1; retry <= maxRetry; retry++) {
			try {
				updateOssComponentList(project, refDiv, refId, ossComponent, ossComponentLicense, isUploadProcess);
				break;
			} catch (PersistenceException e) {
				String message = ExceptionUtils.getRootCauseMessage(e);
		        boolean deadlock = message != null && message.contains("Deadlock found");
		        if (!deadlock) {
		            throw e;
		        }
		        if (retry == maxRetry) {
		            log.error("Deadlock retry exhausted. referenceId={}", refId, e);
		            throw e;
		        }

		        log.warn("Deadlock detected. referenceId={}, retry={}/{}", refId, retry, maxRetry);
		        try {
		            Thread.sleep(100L * retry);
		        } catch (InterruptedException ie) {
		            Thread.currentThread().interrupt();
		            throw new RuntimeException(ie);
		        }
		    }
		}

		if (CoConstDef.FLAG_YES.equals(avoidNull(project.getResetFlag()))) {
			project.setReferenceDiv(refDiv);
			existsAddList(project);
		} else {
			existsAddList(prjAddList);
			insertAddList(prjAddList);
		}
		
		// delete file
		if (project.getCsvFile() != null && project.getCsvFile().size() > 0) {
			deleteUploadFile(project, refDiv);
		}
		
		// 파일 등록
		if (!isEmpty(project.getDepCsvFileId()) || !isEmpty(project.getSrcCsvFileId()) || !isEmpty(project.getSrcAndroidCsvFileId()) || !isEmpty(project.getSrcAndroidNoticeFileId()) || !isEmpty(project.getBinCsvFileId()) || !isEmpty(project.getBinBinaryFileId())){
			projectMapper.updateFileId(project);
			
			if (project.getCsvFileSeq() != null) {
				for (int i = 0; i < project.getCsvFileSeq().size(); i++) {
					projectMapper.updateFileBySeq(project.getCsvFileSeq().get(i));
				}				
			}
		}
		
		// bin android 의 경우 다른 프로젝트에서 load한 정보를 save할 경우, notice html과 result text 정보를 변경한다.
		if (CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(refDiv) && CoConstDef.FLAG_YES.equals(project.getLoadFromAndroidProjectFlag())) {
			if (isEmpty(project.getSrcAndroidResultFileId())) {
				project.setSrcAndroidResultFileId(null);
			}
			
			projectMapper.updateAndroidNoticeFileInfoWithLoadFromProject(project);
		}
	}

	public void updateFileId(Project project) {
		projectMapper.updateFileId(project);
	}
	
	private void deleteUploadFile(Project project, String refDiv) {
		Project prjFileCheck = projectMapper.getProjectBasicInfo(project);
		boolean fileDeleteCheckFlag = false;
		
		if(CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(refDiv)) {
			if(isEmpty(project.getDepCsvFileId()) && !isEmpty(prjFileCheck.getDepCsvFileId())) {
				project.setDepCsvFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
		} else if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(refDiv)) {
			if (project.getCsvFileSeq().size() == 0 && !isEmpty(prjFileCheck.getSrcCsvFileId())) {
				project.setSrcCsvFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
		} else if (CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(refDiv)) {
			if (isEmpty(project.getBinCsvFileId()) && !isEmpty(prjFileCheck.getBinCsvFileId())) {
				project.setBinCsvFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
			if (isEmpty(project.getBinBinaryFileId()) && !isEmpty(prjFileCheck.getBinBinaryFileId())) {
				project.setBinBinaryFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
		} else {
			if (isEmpty(project.getSrcAndroidCsvFileId()) && !isEmpty(prjFileCheck.getSrcAndroidCsvFileId())) {
				project.setSrcAndroidCsvFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
			if (isEmpty(project.getSrcAndroidNoticeFileId()) && !isEmpty(prjFileCheck.getSrcAndroidNoticeFileId())) {
				project.setSrcAndroidNoticeFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
			if(isEmpty(project.getSrcAndroidNoticeXmlId()) && !isEmpty(prjFileCheck.getSrcAndroidNoticeXmlId())) {
				project.setSrcAndroidNoticeXmlFileFlag(CoConstDef.FLAG_YES);
				fileDeleteCheckFlag = true;
			}
		}
		
		if (project.getCsvFile() != null && project.getCsvFile().size() > 0) {
			for (int i = 0; i < project.getCsvFile().size(); i++) {
				projectMapper.updateDeleteYNByFileSeq(project.getCsvFile().get(i));
				fileService.deletePhysicalFile(project.getCsvFile().get(i), "Identification");
				projectMapper.deleteFileBySeq(project.getCsvFile().get(i));
			}
		}
		
		if (fileDeleteCheckFlag) {
			projectMapper.updateFileId2(project);
		}
	}
	
	@Override
	@Transactional
	public void registOss(List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, String refId, String refDiv) {
		updateOssComponentList(new Project(), refDiv, refId, ossComponent, ossComponentLicense, false);
	}

	@Override
	@Transactional
	public void updateOssComponentList(Project project, String refDiv, String refId, List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, boolean isUploadProcess) {
		
		if (isEmpty(refId)) {
			refId = project.getPrjId();
		}
		
		if (!CoConstDef.CD_DTL_COMPONENT_BAT.equals(refDiv) && !CollectionUtils.isEmpty(ossComponent)) {
			Project projectStatus = projectMapper.selectProjectMaster(refId);
			
			// 최초 상태이면 PROG 
			if (StringUtil.isEmpty(projectStatus.getIdentificationStatus())) {
				projectStatus.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
			}
			
			if (CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(refDiv)) {
				if(!StringUtil.isEmpty(project.getIdentificationSubStatusDep())){
					projectStatus.setIdentificationSubStatusDep(project.getIdentificationSubStatusDep());
				} else {
					projectStatus.setIdentificationSubStatusDep(CoConstDef.FLAG_YES);
				}
			} else if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(refDiv)) {
				// 프로젝트 마스터 SRC 사용가능여부가 N 이면 N 그외 Y
				if(!StringUtil.isEmpty(project.getIdentificationSubStatusSrc())){
					projectStatus.setIdentificationSubStatusSrc(project.getIdentificationSubStatusSrc());
				} else {
					projectStatus.setIdentificationSubStatusSrc(CoConstDef.FLAG_YES);
				}
			} else if(CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(refDiv)) {
				// 프로젝트 마스터 SRC 사용가능여부가 N 이면 N 그외 Y
				if(!StringUtil.isEmpty(project.getIdentificationSubStatusBin())){
					projectStatus.setIdentificationSubStatusBin(project.getIdentificationSubStatusBin());
				} else {
					projectStatus.setIdentificationSubStatusBin(CoConstDef.FLAG_YES);
				}
			} else {
				// 프로젝트 마스터 SRC 사용가능여부가 N 이면 N 그외 Y
				if(!StringUtil.isEmpty(project.getIdentificationSubStatusAndroid())){
					projectStatus.setIdentificationSubStatusAndroid(project.getIdentificationSubStatusAndroid());
				} else {
					projectStatus.setIdentificationSubStatusAndroid(CoConstDef.FLAG_YES);
				}
			}

			projectStatus.setModifier(projectStatus.getLoginUserName());
			projectMapper.updateProjectMaster(projectStatus);
		}

		project.setReferenceDiv(refDiv);
		project.setReferenceId(refId);
		
		int ossComponentIdx = projectMapper.selectOssComponentMaxIdx(project);
		// Delete project all components and license
		projectMapper.resetOssComponentsLicense(refId, refDiv);
		projectMapper.resetOssComponents(refId, refDiv);
		
		// loaded components
		Map<String, Long> refLoadedComponents = ossComponent.stream().filter(e -> !isEmpty(e.getRefLoadedVal())).collect(Collectors.groupingBy(ProjectIdentification::getRefLoadedVal, Collectors.counting()));
		
		// 컴포넌트 등록
		if (CollectionUtils.isNotEmpty(ossComponent)) {
			final Map<String, List<OssComponentsLicense>> componentMultiLicenseMap = makeComponentMultiLicenseMap(ossComponentLicense);
			String componentId;
			String downloadLocationUrl;
			String homepageUrl;
			final List<ProjectIdentification> insertOssComponentListWithComponentId = new ArrayList<>();
			final List<ProjectIdentification> insertOssComponentList = new ArrayList<>();
			final List<OssComponentsLicense> insertOssComponentLicenseList = new ArrayList<>();
			for(ProjectIdentification ossBean : ossComponent) {
				// oss_id를 다시 찾는다. (oss name과 oss id가 일치하지 않는 경우가 있을 수 있음)
				ossBean = CommonFunction.findOssIdAndName(ossBean);
				if (isEmpty(ossBean.getOssId())) {
					ossBean.setOssId(null);
				}
				downloadLocationUrl = ossBean.getDownloadLocation();
				if (StringUtil.isEmpty(downloadLocationUrl)) {
					ossBean.setDownloadLocation("");
				}
				homepageUrl = ossBean.getHomepage();
				if (StringUtil.isEmpty(homepageUrl)) {
					ossBean.setHomepage("");
				}
				if (avoidNull(ossBean.getTlsh()).equalsIgnoreCase("TNULL")) {
					ossBean.setTlsh("0");
				}
				componentId = StringUtil.avoidNull(ossBean.getComponentId(), ossBean.getGridId());
				
				// set component licnese
				if(componentMultiLicenseMap.containsKey(componentId)) {
					ossBean.setOssComponentsLicenseList(componentMultiLicenseMap.get(componentId));
				} else {
					ossBean.addOssComponentsLicense(CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE));
				}
				if (!isEmpty(ossBean.getCopyrightText())) {
					ossBean.setCopyrightText(StringUtils.trimWhitespace(ossBean.getCopyrightText()));
				}
				// android project의 경우, bom 처리를 하지 않기 때문에, bom save에서 처리하는 obligation type을 여기서 설정해야한다.
				if(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(refDiv)) {
					ossBean.setObligationType(CommonFunction.checkObligationSelectedLicense(ossBean.getOssComponentsLicenseList()));
					ossBean.setBomWithAndroidFlag(CoConstDef.FLAG_YES);
				}
				
				ossBean.setReferenceId(refId);
				ossBean.setReferenceDiv(refDiv);
				if (StringUtil.isEmpty(ossBean.getComponentIdx())) {
					ossBean.setComponentIdx(Integer.toString(++ossComponentIdx));
				}
				
				// 신규인 경우만 compoentId를 생성
				// 업데이트되는 경우 기존 componentId를 그대로 사용한다.(화면에 표시되는 ID로 커뮤니케이션 이력 유지) 
				if(!componentId.contains(CoConstDef.GRID_NEWROW_DEFAULT_PREFIX)){
					insertOssComponentListWithComponentId.add(ossBean);
				} else {
					insertOssComponentList.add(ossBean);
				}
			}
			
			if (!insertOssComponentList.isEmpty() || !insertOssComponentListWithComponentId.isEmpty()) {
	            try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
	                ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
	                int saveCnt = 0;
	                for (ProjectIdentification bean : insertOssComponentListWithComponentId) {
	                    mapper.insertSrcOssList(bean);
	                    if(saveCnt++ == 200) {
	                        sqlSession.flushStatements();
	                        saveCnt = 0;
	                    }
	                }
	                for (ProjectIdentification bean : insertOssComponentList) {
	                    mapper.insertSrcOssList(bean);
	                    if(saveCnt++ == 200) {
	                        sqlSession.flushStatements();
	                        saveCnt = 0;
	                    }
	                }
	                
	                if (saveCnt > 0) {
	                    sqlSession.flushStatements();
	                }
	                insertOssComponentLicenseList.addAll(getInsertOssComponentLicenseList(insertOssComponentListWithComponentId));
	                insertOssComponentLicenseList.addAll(getInsertOssComponentLicenseList(insertOssComponentList));
	                
	                saveCnt = 0;
	                for (OssComponentsLicense bean : insertOssComponentLicenseList) {
	                    mapper.registComponentLicense(bean);
	                    if (saveCnt++ == 200) {
	                        sqlSession.flushStatements();
	                        saveCnt = 0;
	                    }
	                }
	                if (saveCnt > 0) {
	                    sqlSession.flushStatements();
	                }
	                sqlSession.commit();
	            }
	            
	            insertOssComponentListWithComponentId.clear();
	            insertOssComponentList.clear();
	            insertOssComponentLicenseList.clear();
	        }
		}
		
		if (!isUploadProcess) {
			List<Project> refLoadedProjectList = projectMapper.selectProjectAddList(refId, refDiv);
			project.setPrjId(refId);
			List<Map<String, Object>> refLoadedFileList = projectMapper.selectFileList(project);
			
			if (CollectionUtils.isNotEmpty(refLoadedProjectList)) {
				for (Project refLoadedProject : refLoadedProjectList) {
					String count = CoConstDef.NUM_ZERO;
					if (refLoadedComponents.containsKey(refLoadedProject.getReferenceId())) {
						count = String.valueOf(refLoadedComponents.get(refLoadedProject.getReferenceId()));
					}
					refLoadedProject.setComponentCount(count);
					projectMapper.updateProjectAddList(refLoadedProject);
				}
			}
			if (CollectionUtils.isNotEmpty(refLoadedFileList)) {
				for (Map<String, Object> refLoadedFile : refLoadedFileList) {
					String fileSeq = String.valueOf(refLoadedFile.get("fileSeq"));
					String componentCount = CoConstDef.NUM_ZERO;
					if (refLoadedComponents.containsKey(fileSeq)) {
						componentCount = String.valueOf(refLoadedComponents.get(fileSeq));
					}
					projectMapper.updateProjectFileList(refId, refDiv, fileSeq, componentCount);
				}
			}
		}
		
//	
//		
//		
//		// 컴포넌트 마스터 라이센스 지우기
//		ProjectIdentification prj = new ProjectIdentification();
//		
//		if (isEmpty(refId)) {
//			refId = project.getPrjId();
//		}
//		
//		prj.setReferenceId(refId);
//		prj.setReferenceDiv(refDiv);
//		List<OssComponents> componentId = projectMapper.selectComponentId(prj);
//		
//		for (int i = 0; i < componentId.size(); i++) {
//			projectMapper.deleteOssComponentsLicense(componentId.get(i));
//		}
//		
//		if (!CoConstDef.CD_DTL_COMPONENT_BAT.equals(refDiv)) {
//			if (!ossComponent.isEmpty()) {
//				Project projectStatus = projectMapper.selectProjectMaster(refId);
//				
//				// 최초 상태이면 PROG 
//				if (StringUtil.isEmpty(projectStatus.getIdentificationStatus())) {
//					projectStatus.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
//				}
//				
//				if (CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(refDiv)) {
//					if(!StringUtil.isEmpty(project.getIdentificationSubStatusDep())){
//						projectStatus.setIdentificationSubStatusDep(project.getIdentificationSubStatusDep());
//					} else {
//						projectStatus.setIdentificationSubStatusDep(CoConstDef.FLAG_YES);
//					}
//				} else if (CoConstDef.CD_DTL_COMPONENT_ID_SRC.equals(refDiv)) {
//					// 프로젝트 마스터 SRC 사용가능여부가 N 이면 N 그외 Y
//					if (!StringUtil.isEmpty(project.getIdentificationSubStatusSrc())){
//						projectStatus.setIdentificationSubStatusSrc(project.getIdentificationSubStatusSrc());
//					} else {
//						projectStatus.setIdentificationSubStatusSrc(CoConstDef.FLAG_YES);
//					}
//				} else if (CoConstDef.CD_DTL_COMPONENT_ID_BIN.equals(refDiv)) {
//					// 프로젝트 마스터 SRC 사용가능여부가 N 이면 N 그외 Y
//					if (!StringUtil.isEmpty(project.getIdentificationSubStatusBin())){
//						projectStatus.setIdentificationSubStatusBin(project.getIdentificationSubStatusBin());
//					} else {
//						projectStatus.setIdentificationSubStatusBin(CoConstDef.FLAG_YES);
//					}
//				} else {
//					// 프로젝트 마스터 SRC 사용가능여부가 N 이면 N 그외 Y
//					if (!StringUtil.isEmpty(project.getIdentificationSubStatusAndroid())){
//						projectStatus.setIdentificationSubStatusAndroid(project.getIdentificationSubStatusAndroid());
//					} else {
//						projectStatus.setIdentificationSubStatusAndroid(CoConstDef.FLAG_YES);
//					}
//				}
//	
//				projectStatus.setModifier(projectStatus.getLoginUserName());
//				projectMapper.updateProjectMaster(projectStatus);
//			}
//		}
//
//		project.setReferenceDiv(refDiv);
//		project.setReferenceId(refId);
//		
//		int ossComponentIdx = projectMapper.selectOssComponentMaxIdx(project);
//		
//		//deleteRows
//		List<String> deleteRows = new ArrayList<String>();
//		
//		// 컴포넌트 등록	
//		for (int i = 0; i < ossComponent.size(); i++) {
//			// SRC STATUS 등록
//			
//			ProjectIdentification ossBean = ossComponent.get(i);
//			
//			// oss_id를 다시 찾는다. (oss name과 oss id가 일치하지 않는 경우가 있을 수 있음)
//			ossBean = CommonFunction.findOssIdAndName(ossBean);
//			if (isEmpty(ossBean.getOssId())) {
//				ossBean.setOssId(null);
//			}
//			
//			String downloadLocationUrl = ossBean.getDownloadLocation();
//			String homepageUrl = ossBean.getHomepage();
//			
//			if (!isEmpty(downloadLocationUrl)) {
//				if (downloadLocationUrl.endsWith("/")) {
//					ossBean.setDownloadLocation(downloadLocationUrl.substring(0, downloadLocationUrl.length()-1));
//				}
//			}
//			
//			if (!isEmpty(homepageUrl)) {
//				if (homepageUrl.endsWith("/")) {
//					ossBean.setHomepage(homepageUrl.substring(0, homepageUrl.length()-1));
//				}
//			}
//			
//			//update
//			if (!ossBean.getGridId().contains(CoConstDef.GRID_NEWROW_DEFAULT_PREFIX)){
//				//ossComponents 등록
//				// android project의 경우, bom 처리를 하지 않기 때문에, bom save에서 처리하는 obligation type을 여기서 설정해야한다.
//				if (CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(refDiv)) {
//					List<OssComponentsLicense> _list = new ArrayList<>();
//					
//					if (CoConstDef.LICENSE_DIV_MULTI.equals(ossBean.getLicenseDiv())) {
//						for (List<ProjectIdentification> comLicenseList : ossComponentLicense) {
//							for (ProjectIdentification comLicense : comLicenseList) {
//								if (ossBean.getComponentId().equals(comLicense.getComponentId())){
//									// multi license oss에 license를 추가한 경우, license 명을 입력하지 않은 경우는 무시
//									if (isEmpty(comLicense.getLicenseName()) && isEmpty(comLicense.getLicenseText()) && isEmpty(comLicense.getOssCopyright())) {
//										continue;
//									}
//									
//									_list.add(CommonFunction.reMakeLicenseBean(comLicense, CoConstDef.LICENSE_DIV_MULTI));
//								}
//							}
//						}
//					} else {
//						_list.add(CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE));
//					}
//					
//					ossBean.setObligationType(CommonFunction.checkObligationSelectedLicense(_list));
//					ossBean.setBomWithAndroidFlag(CoConstDef.FLAG_YES);
//				}
//				
//				projectMapper.updateSrcOssList(ossBean);
//				deleteRows.add(ossBean.getComponentId());
//				
//				//멀티라이센스일 경우
//				if (CoConstDef.LICENSE_DIV_MULTI.equals(ossBean.getLicenseDiv())){
//					List<String> duplicateLicense = new ArrayList<String>();
//					for (List<ProjectIdentification> comLicenseList : ossComponentLicense) {
//						for (ProjectIdentification comLicense : comLicenseList) {
//							if (ossBean.getComponentId().equals(comLicense.getComponentId())){
//								if (!isEmpty(comLicense.getLicenseId()) && duplicateLicense.contains(comLicense.getLicenseId())) {
//									continue;
//								}
//								
//								// multi license oss에 license를 추가한 경우, license 명을 입력하지 않은 경우는 무시
//								if ((isEmpty(comLicense.getLicenseName()) 
//										&& isEmpty(comLicense.getLicenseText()) 
//										&& isEmpty(comLicense.getOssCopyright()))) {
//									OssComponentsLicense license = CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE);
//									projectMapper.registComponentLicense(license);
//									break;
//								}
//								
//								OssComponentsLicense license = CommonFunction.reMakeLicenseBean(comLicense, CoConstDef.LICENSE_DIV_MULTI);
//								duplicateLicense.add(comLicense.getLicenseId());
//								
//								// 라이센스 등록
//								projectMapper.registComponentLicense(license);
//							}
//						}
//					}
//				} else { //싱글라이센스일경우
//					OssComponentsLicense license = CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE);
//					// 라이센스 등록
//					projectMapper.registComponentLicense(license);
//				}
//			} else { //insert
//				//ossComponents 등록
//				String exComponentId = ossBean.getGridId();
//				ossBean.setReferenceId(refId);
//				ossBean.setReferenceDiv(refDiv);
//				
//				// android project의 경우, bom 처리를 하지 않기 때문에, bom save에서 처리하는 obligation type을 여기서 설정해야한다.
//				if (CoConstDef.CD_DTL_COMPONENT_ID_ANDROID.equals(refDiv)) {
//					List<OssComponentsLicense> _list = new ArrayList<>();
//					
//					if (CoConstDef.LICENSE_DIV_MULTI.equals(ossBean.getLicenseDiv())) {
//
//						for (List<ProjectIdentification> comLicenseList : ossComponentLicense) {
//							for (ProjectIdentification comLicense : comLicenseList) {
//								String gridId = comLicense.getGridId();
//								
//								if (isEmpty(gridId)) {
//									continue;
//								}
//								
//								gridId = gridId.split("-")[0];
//								
//								if (exComponentId.equals(comLicense.getComponentId())
//										|| exComponentId.equals(gridId)){
//									_list.add(CommonFunction.reMakeLicenseBean(comLicense, CoConstDef.LICENSE_DIV_MULTI));
//								}
//							}
//						}
//					} else {
//						_list.add(CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE));
//					}
//					
//					ossBean.setObligationType(CommonFunction.checkObligationSelectedLicense(_list));
//					ossBean.setBomWithAndroidFlag(CoConstDef.FLAG_YES);
//				}
//				
//				// insert시 매번 max idx를 select 하면 
//				ossBean.setComponentIdx(Integer.toString(ossComponentIdx++));
//				projectMapper.insertSrcOssList(ossBean);
//				deleteRows.add(ossBean.getComponentId());
//				
//				//멀티라이센스일 경우
//				if (CoConstDef.LICENSE_DIV_MULTI.equals(ossBean.getLicenseDiv())){
//					List<String> duplicateLicense = new ArrayList<String>();
//					for (List<ProjectIdentification> comLicenseList : ossComponentLicense) {
//						for (ProjectIdentification comLicense : comLicenseList) {
//							String gridId = comLicense.getGridId();
//							
//							if (isEmpty(gridId)) {
//								continue;
//							}
//							
//							gridId = gridId.split("-")[0];
//							
//							if (exComponentId.equals(comLicense.getComponentId()) || exComponentId.equals(gridId)){
//								if (!isEmpty(comLicense.getLicenseId()) && duplicateLicense.contains(comLicense.getLicenseId())) {
//									continue;
//								}
//								
//								// multi license oss에 license를 추가한 경우, license 명을 입력하지 않은 경우는 무시
//								if ((isEmpty(comLicense.getLicenseName()) 
//									&& isEmpty(comLicense.getLicenseText()) 
//									&& isEmpty(comLicense.getOssCopyright()))) {
//									OssComponentsLicense license = CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE);
//									projectMapper.registComponentLicense(license);
//									break;
//								}
//								
//								OssComponentsLicense license = CommonFunction.reMakeLicenseBean(comLicense, CoConstDef.LICENSE_DIV_MULTI);
//								// 컴포넌트 ID 설정
//								license.setComponentId(ossBean.getComponentId());
//								duplicateLicense.add(comLicense.getLicenseName()); 
//								
//								// 라이센스 등록
//								projectMapper.registComponentLicense(license);
//							}
//						}
//					}
//				} else { // 싱글라이센스일경우
//					OssComponentsLicense license = CommonFunction.reMakeLicenseBean(ossBean, CoConstDef.LICENSE_DIV_SINGLE);
//					// 라이센스 등록
//					projectMapper.registComponentLicense(license);
//				}
//			}
//		}
//		
//		// delete
//		OssComponents param = new OssComponents();
//		param.setReferenceDiv(refDiv);
//		param.setReferenceId(refId);
//		param.setOssComponentsIdList(deleteRows);
//		
//		projectMapper.deleteOssComponentsWithIds(param);
	}
	
	/**
	 * make component license list
	 * @param ossComponentList
	 * @return
	 */
	private List<OssComponentsLicense> getInsertOssComponentLicenseList(List<ProjectIdentification> ossComponentList) {
		final List<OssComponentsLicense> insertOssComponentLicenseList = new ArrayList<>();
		ossComponentList.stream()
		.filter(regComponet -> !CollectionUtils.isEmpty(regComponet.getOssComponentsLicenseList()))
		.forEach(regComponet -> regComponet.getOssComponentsLicenseList().forEach(_license -> {
			_license.setComponentId(regComponet.getComponentId());
			insertOssComponentLicenseList.add(_license);
		}));
		return insertOssComponentLicenseList;
	}

	/**
	 * make component Multi license Map List
	 * @param ossComponentLicense
	 * @return
	 */
	private Map<String, List<OssComponentsLicense>> makeComponentMultiLicenseMap(List<List<ProjectIdentification>> ossComponentLicense) {
		final Map<String, List<OssComponentsLicense>> componentMultiLicenseMap = new HashMap<>();
		List<OssComponentsLicense> licenseList;
		String _componentId;
		String _licenseId;
		for (List<ProjectIdentification> compLicenseList : ossComponentLicense) {
			String licenseDiv = compLicenseList.size() > 1 ? CoConstDef.LICENSE_DIV_MULTI : CoConstDef.LICENSE_DIV_SINGLE;
			for (ProjectIdentification compLicense : compLicenseList) {
				_componentId = isEmpty(compLicense.getComponentId()) ? compLicense.getGridId() : compLicense.getComponentId();
				_licenseId = compLicense.getLicenseId();
				if(componentMultiLicenseMap.containsKey(_componentId)) {
					licenseList = componentMultiLicenseMap.get(_componentId);
				} else {
					licenseList = new ArrayList<>();
				}
				
				// multi license oss에 license 명을 입력하지 않은 경우는 Single license
				if((StringUtil.isEmpty(compLicense.getLicenseName()) 
						&& StringUtil.isEmpty(compLicense.getLicenseText()) 
						&& StringUtil.isEmpty(compLicense.getOssCopyright()))) {
					break;
				}
				
				// check duplicate license id
				boolean isDuplicatedLicenseId = false;
				for(OssComponentsLicense _license : licenseList) {
					if(!StringUtil.isEmpty(_licenseId) && StringUtil.avoidNull(_license.getLicenseId(), "").equals(_licenseId)) {
						isDuplicatedLicenseId = true;
						break;
					}
				}
				if(isDuplicatedLicenseId) {
					continue;
				}

				licenseList.add(CommonFunction.reMakeLicenseBean(compLicense, licenseDiv));
				componentMultiLicenseMap.put(_componentId, licenseList);
			}
		}
		return componentMultiLicenseMap;
	}
	

	private void addOssComponentByBinaryInfo(List<OssComponents> componentList, Map<String, List<Map<String, Object>>> binaryRegInfoMap) {
		for (OssComponents bean : componentList) {
			String binaryName = avoidNull(bean.getBinaryName());
			String componentId = bean.getComponentId();
			
			if (isEmpty(binaryName)) {
				continue;
			}
			
			if (!binaryRegInfoMap.containsKey(binaryName)) {
				continue;
			}
			
			List<Map<String, Object>> binaryInfoList = (List<Map<String, Object>>) binaryRegInfoMap.get(binaryName);
			
			boolean addOssComponentFlag = false;
			for (Map<String, Object> binaryInfo : binaryInfoList) {
				if (binaryInfo.containsKey("ossName")) {
					Map<String, OssMaster> ossInfo = CoCodeManager.OSS_INFO_UPPER;
					String ossName = (String) binaryInfo.get("ossName");
					String ossVersion = "";
					String _binaryLicenseStr = "";
					
					if (binaryInfo.containsKey("ossVersion")) {
						ossVersion = (String) binaryInfo.get("ossVersion");
					}
					
					if (binaryInfo.containsKey("license")) {
						_binaryLicenseStr = (String) binaryInfo.get("license");
					}
					
					
					String key = ossName + "_" + ossVersion;
					
					OssMaster ossBean = ossInfo.get(key.toUpperCase());
					boolean isEmptyOss = (ossBean == null || "-".equals(ossName));
					
					// update를 위해
					// ossmaster => projectIdentification 으로 변한
					ProjectIdentification updateBean = new ProjectIdentification();
					
					if (ossBean != null) {
						if (!isEmptyOss) {
							updateBean.setOssId(ossBean.getOssId());
						}
						
						updateBean.setOssName(isEmptyOss ? "-" : ossBean.getOssNameTemp()); // nick name으로 일치하는 경우도 있기때문에, 원본이름을 설정(temp)
						updateBean.setOssVersion(isEmptyOss ? ossVersion : ossBean.getOssVersion());
						updateBean.setDownloadLocation(isEmptyOss ? "" : ossBean.getDownloadLocation());
						updateBean.setHomepage(isEmptyOss ? "" : ossBean.getHomepage());
						updateBean.setCopyrightText(isEmptyOss ? "" : ossBean.getCopyright());
					} else {
						updateBean.setOssId(null);
						updateBean.setOssName(ossName); // nick name으로 일치하는 경우도 있기때문에, 원본이름을 설정(temp)
						updateBean.setOssVersion(ossVersion);
						updateBean.setDownloadLocation(null);
						updateBean.setHomepage(null);
						updateBean.setCopyrightText(null);
					}
					
					// 기존값 유지
					updateBean.setFilePath(bean.getFilePath()); 
					updateBean.setExcludeYn(bean.getExcludeYn());
					updateBean.setBinaryName(bean.getBinaryName());
					updateBean.setBinaryNotice(bean.getBinaryNotice());
					updateBean.setCustomBinaryYn(bean.getCustomBinaryYn());
					
					// 하나의 binary에 대해서 여러개의 OSS가 적용된 경우, 최초 한번만 업데이트하고 이후부터는 신규 등록한다.
					if (addOssComponentFlag) {
						updateBean.setReferenceId(bean.getReferenceId());
						updateBean.setReferenceDiv(bean.getReferenceDiv());
						
						projectMapper.insertOssComponents(updateBean);
						
						componentId = updateBean.getComponentId();
					} else {
						updateBean.setComponentId(componentId);
						projectMapper.updateSrcOssList(updateBean);
						addOssComponentFlag = true;
						
						// 기존 license 삭제
						projectMapper.deleteOssComponentsLicense(bean);
					}
						
					List<String> selectedLicenseIdList = new ArrayList<>();
					
					if (!isEmpty(_binaryLicenseStr)) {
						for (String _licenseName : _binaryLicenseStr.split(",")) {
							if (isEmpty(_licenseName)) {
								continue;
							}
							
							_licenseName = _licenseName.trim();
							
							String _licenseId = CommonFunction.getLicenseIdByName(_licenseName);
							
							if (!isEmpty(_licenseId)) {
								selectedLicenseIdList.add(_licenseId);
							}
						}
					}
					
					List<OssComponentsLicense> updateLicenseList = new ArrayList<>();
						
					// oss name이 하이픈이 아니라면, OSS List에 등록된 정보를 기준으로 취합
					if (!isEmptyOss) {
						boolean hasSelectedLicense = false;
						
						for (OssLicense license : ossBean.getOssLicenses()) {
							OssComponentsLicense componentLicense = new OssComponentsLicense();
							
							componentLicense.setComponentId(componentId);
							componentLicense.setLicenseId(license.getLicenseId());
							componentLicense.setLicenseName(license.getLicenseName());
							// license text 설정은 불필요함
							
							if (selectedLicenseIdList.contains(componentLicense.getLicenseId())) {
								hasSelectedLicense = true;
								componentLicense.setExcludeYn(CoConstDef.FLAG_NO);
							}
							
							updateLicenseList.add(componentLicense);
						}
						
						for (OssComponentsLicense license : updateLicenseList) {
							if (hasSelectedLicense) {
								license.setExcludeYn(avoidNull(license.getExcludeYn(), CoConstDef.FLAG_YES));
							} else {
								license.setExcludeYn(CoConstDef.FLAG_NO);
							}
							
							projectMapper.insertOssComponentsLicense(license);
						}
					} else {
						// oss name이 하이픈이라면 라이선스 binary db에 등록된 license 정보를 그대로 등록한다.
						// 이러한 경우는 license가 복수개로 등록되어 있을 수 없음
						OssComponentsLicense license = new OssComponentsLicense();
						license.setExcludeYn(CoConstDef.FLAG_NO);
						license.setComponentId(componentId);
						
						// binary db에 등록된 license 정보가 license master에 등록되어 있다면 master 정보를 사용
						if (!isEmpty(_binaryLicenseStr) && CoCodeManager.LICENSE_INFO_UPPER.containsKey(_binaryLicenseStr.toUpperCase().trim())) {
							LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_UPPER.get(_binaryLicenseStr.toUpperCase().trim());
							license.setLicenseId(licenseMaster.getLicenseId());
							license.setLicenseName(avoidNull(licenseMaster.getShortIdentifier(), licenseMaster.getLicenseName()));
						} else {
							// 등록되어 있지 않다면, license name만 등록한다.
							// 이러한 경우는 사실항 존재할 수 없음
							license.setLicenseName(avoidNull(_binaryLicenseStr));
						}
						
						projectMapper.insertOssComponentsLicense(license);
					}
				}
			}
		}
	}
	

	private void addOssComponentByBinaryInfoAndroid(List<OssComponents> componentList, Map<String, List<Map<String, Object>>> binaryRegInfoMap) {
		for (OssComponents bean : componentList) {
			String binaryName = avoidNull(bean.getBinaryName());
			
			if (binaryName.indexOf("/") > -1) {
				binaryName = binaryName.substring(binaryName.lastIndexOf("/") + 1);
			}
			
			if (isEmpty(binaryName)) {
				continue;
			}
			
			// 사용자가 입력한 oss가 있으면 설정하지 않음
			if (!isEmpty(bean.getOssName())) {
				continue;
			}
			
			if (!binaryRegInfoMap.containsKey(binaryName)) {
				continue;
			}
			
			List<Map<String, Object>> binaryInfoList = binaryRegInfoMap.get(binaryName);
			
			boolean addOssComponentFlag = false;
			
			for (Map<String, Object> binaryInfo : binaryInfoList) {
				if (binaryInfo.containsKey("ossName")) {
					Map<String, OssMaster> ossInfo = CoCodeManager.OSS_INFO_UPPER;
					String ossName = (String) binaryInfo.get("ossName");
					String ossVersion = "";
					String _binaryLicenseStr = "";
					
					if (binaryInfo.containsKey("ossVersion")) {
						ossVersion = (String) binaryInfo.get("ossVersion");
					}
					
					if (binaryInfo.containsKey("license")) {
						_binaryLicenseStr = (String) binaryInfo.get("license");
					}
					
					String key = ossName + "_" + ossVersion;
					
					if ("-".equals(ossName) || ossInfo.containsKey(key.toUpperCase())) {
						// oss name + version 이 일치하는 oss 가 존재하면, update 한다.
						boolean isEmptyOss = "-".equals(ossName);
						OssMaster ossBean = ossInfo.get(key.toUpperCase());
						
						// update를 위해
						// ossmaster => projectIdentification 으로 변한
						ProjectIdentification updateBean = new ProjectIdentification();
						
						if (!isEmptyOss) {
							updateBean.setOssId(ossBean.getOssId());
						}
						
						updateBean.setOssName(isEmptyOss ? "-" : ossBean.getOssNameTemp()); // nick name으로 일치하는 경우도 있기때문에, 원본이름을 설정(temp)
						updateBean.setOssVersion(isEmptyOss ? ossVersion : ossBean.getOssVersion());
						updateBean.setDownloadLocation(isEmptyOss ? "" : ossBean.getDownloadLocation());
						updateBean.setHomepage(isEmptyOss ? "" : ossBean.getHomepage());
						updateBean.setCopyrightText(isEmptyOss ? "" : ossBean.getCopyright());
						
						// 기존값 유지
						updateBean.setFilePath(bean.getFilePath()); 
						updateBean.setExcludeYn(bean.getExcludeYn());
						updateBean.setBinaryName(bean.getBinaryName());
						updateBean.setBinaryNotice(bean.getBinaryNotice());
						updateBean.setCustomBinaryYn(bean.getCustomBinaryYn());
						
						// 하나의 binary에 대해서 여러개의 OSS가 적용된 경우, 최초 한번만 업데이트하고 이후부터는 신규 등록한다.
						if (addOssComponentFlag) {
							updateBean.setReferenceId(bean.getReferenceId());
							updateBean.setReferenceDiv(bean.getReferenceDiv());
							
							projectMapper.insertOssComponents(updateBean);
						} else {
							updateBean.setComponentId(bean.getComponentId());
							
							projectMapper.updateSrcOssList(updateBean);
							addOssComponentFlag = true;
							
							// 기존 license 삭제
							projectMapper.deleteOssComponentsLicense(bean);
						}
						

						List<String> selectedLicenseIdList = new ArrayList<>();
						
						if (!isEmpty(_binaryLicenseStr)) {
							for (String _licenseName : _binaryLicenseStr.split(",")) {
								if (isEmpty(_licenseName)) {
									continue;
								}
								
								_licenseName = _licenseName.trim();
								String _licenseId = CommonFunction.getLicenseIdByName(_licenseName);
								
								if (!isEmpty(_licenseId)) {
									selectedLicenseIdList.add(_licenseId);
								}
							}
						}
						List<OssComponentsLicense> updateLicenseList = new ArrayList<>();
						
						// oss name이 하이픈이 아니라면, OSS List에 등록된 정보를 기준으로 취합
						if (!isEmptyOss) {
							boolean hasSelectedLicense = false;
							
							for (OssLicense license : ossBean.getOssLicenses()) {
								OssComponentsLicense componentLicense = new OssComponentsLicense();
								componentLicense.setComponentId(bean.getComponentId());
								componentLicense.setLicenseId(license.getLicenseId());
								componentLicense.setLicenseName(license.getLicenseName());
								
								// license text 설정은 불필요함
								if (selectedLicenseIdList.contains(componentLicense.getLicenseId())) {
									hasSelectedLicense = true;
									componentLicense.setExcludeYn(CoConstDef.FLAG_NO);
								}
								
								updateLicenseList.add(componentLicense);
							}
							
							for (OssComponentsLicense license : updateLicenseList) {
								if (hasSelectedLicense) {
									license.setExcludeYn(avoidNull(license.getExcludeYn(), CoConstDef.FLAG_YES));
								} else {
									license.setExcludeYn(CoConstDef.FLAG_NO);
								}
								
								projectMapper.insertOssComponentsLicense(license);
							}
						} else {
							// oss name이 하이픈이라면 라이선스 binary db에 등록된 license 정보를 그대로 등록한다.
							// 이러한 경우는 license가 복수개로 등록되어 있을 수 없음
							OssComponentsLicense license = new OssComponentsLicense();
							license.setExcludeYn(CoConstDef.FLAG_NO);
							license.setComponentId(addOssComponentFlag ? updateBean.getComponentId() : bean.getComponentId());
							
							// binary db에 등록된 license 정보가 license master에 등록되어 있다면 master 정보를 사용
							if (!isEmpty(_binaryLicenseStr) && CoCodeManager.LICENSE_INFO_UPPER.containsKey(_binaryLicenseStr.toUpperCase().trim())) {
								LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_UPPER.get(_binaryLicenseStr.toUpperCase().trim());
								license.setLicenseId(licenseMaster.getLicenseId());
								license.setLicenseName(avoidNull(licenseMaster.getShortIdentifier(), licenseMaster.getLicenseName()));
							} else {
								// 등록되어 있지 않다면, license name만 등록한다.
								// 이러한 경우는 사실항 존재할 수 없음
								license.setLicenseName(avoidNull(_binaryLicenseStr));
							}
							
							projectMapper.insertOssComponentsLicense(license);
						}				
					}
				}
			}
		}
	}

	@Override
	public Map<String, List<String>> nickNameValid(String prjId, List<ProjectIdentification> ossComponentList, List<List<ProjectIdentification>> ossComponentLicenseList) {
		List<String> ossNickNameCheckResult = new ArrayList<>();
		List<String> licenseNickNameCheckResult = new ArrayList<>();
		Map<String, List<String>> result = new HashMap<String, List<String>>();
		
		Set<String> ossCheckParam = new HashSet<>();
		List<String> licenseCheckParam = new ArrayList<>();
		
		List<ProjectIdentification> adminCheckList = projectMapper.selectAdminCheckList(prjId);
		List<String> refComponentIdList = new ArrayList<>();
		List<String> ossNameVersionList = new ArrayList<>();
		Map<String, String> ossComponentInfo = new HashMap<>();
		
		for (ProjectIdentification pi : adminCheckList) {
			refComponentIdList.add(pi.getRefComponentId());
			if (!pi.getOssName().isEmpty() && !pi.getOssName().equals("")) {
				String ossName = CoCodeManager.OSS_INFO_UPPER_NAMES.get(pi.getOssName().toUpperCase());
				ossNameVersionList.add((ossName + "_" + avoidNull(pi.getOssVersion())).toUpperCase());
			}
		}
		
		for (ProjectIdentification bean : ossComponentList) {
			String _ossName = avoidNull(bean.getOssName()).trim();
			String _ossVersion = avoidNull(bean.getOssVersion().trim(), "N/A");
			String _componentId = avoidNull(bean.getComponentId(), bean.getGridId());
			ossComponentInfo.put(_componentId, _ossName + " (" + _ossVersion + ")");
			
			if (!isEmpty(_ossName) && !"-".equals(_ossName)) {
				boolean adminCheckFlag = false;
				if (refComponentIdList.contains(bean.getComponentId()) || ossNameVersionList.contains((_ossName + "_" + avoidNull(bean.getOssVersion())).toUpperCase())) {
					adminCheckFlag = true;
				}
				if (!adminCheckFlag) {
					ossCheckParam.add(_ossName);
				}
			}
			
			if (CoConstDef.LICENSE_DIV_MULTI.equals(bean.getLicenseDiv())) {
				// 여기서 할 필요 없음
			} else {
				String _licenseName = avoidNull(bean.getLicenseName()).trim();
				if (!isEmpty(_licenseName) && !licenseCheckParam.contains(_licenseName)) {
					licenseCheckParam.add(_componentId + "|" + _licenseName);
				}
			}
		}

		// multi license의 경우 nickname check대상 추출
		for (List<ProjectIdentification> licenseList : ossComponentLicenseList) {
			for (ProjectIdentification licenseBean : licenseList) {
				String _componentId = avoidNull(licenseBean.getComponentId(), licenseBean.getGridId());
				String _licenseName = avoidNull(licenseBean.getLicenseName()).trim();
				
				if (!isEmpty(_licenseName) && !licenseCheckParam.contains(_licenseName)) {
					licenseCheckParam.add(_componentId + "|" + _licenseName);
				}
			}
		}
		
		List<OssMaster> ossNickNameList = null;
		
		if (!ossCheckParam.isEmpty()) {
			OssMaster param = new OssMaster();
			param.setOssNames(ossCheckParam.toArray(new String[0]));
			ossNickNameList = projectMapper.checkOssNickName(param);
			
			if (CollectionUtils.isNotEmpty(ossNickNameList)) {
				for (OssMaster bean : ossNickNameList) {
					String _disp = bean.getOssNickname() + "|" + bean.getOssName();
					if (!ossNickNameCheckResult.contains(_disp)) {
						ossNickNameCheckResult.add(_disp);
					}
				}
			}
		}
		
		if (!licenseCheckParam.isEmpty()) {
			Map<String, Map<String, String>> licenseCheckMap = new HashMap<>();
			
			for (String checkParam : licenseCheckParam) {
				String componentId = checkParam.split("[|]")[0];
				String licenseName = checkParam.split("[|]")[1];
				String ossInfo = ossComponentInfo.get(componentId);
				
				if (CoCodeManager.LICENSE_INFO_UPPER.containsKey(licenseName.toUpperCase())) {
					LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_UPPER.get(licenseName.toUpperCase());
					if (licenseMaster.getLicenseNicknameList() != null && !licenseMaster.getLicenseNicknameList().isEmpty()) {
						for (String s : licenseMaster.getLicenseNicknameList()) {
							if (licenseName.equalsIgnoreCase(s)) {
								Map<String, String> checkMap = null;
								if (licenseCheckMap.containsKey(ossInfo)) {
									checkMap = licenseCheckMap.get(ossInfo);
								} else {
									checkMap = new HashMap<>();
								}
								checkMap.put(licenseName, avoidNull(licenseMaster.getShortIdentifier(), licenseMaster.getLicenseNameTemp()));
								licenseCheckMap.put(ossInfo, checkMap);
							}
						}
					}
				}
			}
			
			if (!licenseCheckMap.isEmpty()) {
				for (String ossInfo : licenseCheckMap.keySet()) {
					Map<String, String> licenseMap = licenseCheckMap.get(ossInfo);
					String nicknames = "";
					String changeNames = "";
					
					for (String nickname : licenseMap.keySet()) {
						nicknames += nickname + ",";
						changeNames += licenseMap.get(nickname) + ",";
					}
					nicknames = nicknames.substring(0, nicknames.length()-1);
					changeNames = changeNames.substring(0, changeNames.length()-1);
					
					String disp = ossInfo + "|" + nicknames + "|" + changeNames;
					if (!licenseNickNameCheckResult.contains(disp)) {
						licenseNickNameCheckResult.add(disp);
					}
				}
			}
		}
		
		result.put("OSS", ossNickNameCheckResult);
		result.put("LICENSE", licenseNickNameCheckResult);
		
		return result;
	}

	@Override
	public void registCommentWithNickNameValid(String prjId, List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, String referenceDiv) {
		registCommentWithNickNameValid(prjId, ossComponent, ossComponentLicense, referenceDiv, null);
	}

	@Override
	public void registCommentWithNickNameValid(String prjId, List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, String referenceDiv, String userId) {
		String resultSb = makeNickNameValidResult(prjId, ossComponent, ossComponentLicense, true);
		if (!isEmpty(resultSb)) {
			String referenceDivStr = "";
			switch (referenceDiv) {
				case CoConstDef.CD_DTL_COMPONENT_ID_DEP : referenceDivStr = "DEP"; break;
				case CoConstDef.CD_DTL_COMPONENT_ID_SRC : referenceDivStr = "SRC"; break;
				case CoConstDef.CD_DTL_COMPONENT_ID_BIN : referenceDivStr = "BIN"; break;
				default :
				break;
			}

			CommentsHistory commentHisBean = new CommentsHistory();
			commentHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS);
			commentHisBean.setReferenceId(prjId);
			commentHisBean.setExpansion1(referenceDivStr);
			commentHisBean.setContents(resultSb);
			if (!isEmpty(userId)) {
				commentHisBean.setLoginUserName(userId);
			}
			commentService.registComment(commentHisBean, false);
		}
	}

	@Override
	public String makeNickNameValidResult(String prjId, List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense) {
		return makeNickNameValidResult(prjId, ossComponent, ossComponentLicense, false);
	}

	@Override
	public String makeNickNameValidResult(String prjId, List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense, boolean foldTable) {
		Map<String, List<String>> result = nickNameValid(prjId, ossComponent, ossComponentLicense);
		return makeNickNameValidResult(result, foldTable);
	}

	@Override
	public Map<String, String> makeNickNameValidResultSet(String prjId, List<ProjectIdentification> ossComponent, List<List<ProjectIdentification>> ossComponentLicense) {
		Map<String, List<String>> result = nickNameValid(prjId, ossComponent, ossComponentLicense);
		Map<String, String> resultSet = new HashMap<>();
		resultSet.put("unfolded", makeNickNameValidResult(result, false));
		resultSet.put("folded", makeNickNameValidResult(result, true));

		return resultSet;
	}

	private String makeNickNameValidResult(Map<String, List<String>> result, boolean foldTable) {
		if (MapUtils.isEmpty(result)) {
			return "";
		}

		List<String> ossNickList = result.get("OSS");
		List<String> licenseNickList = result.get("LICENSE");
		StringBuffer resultSb = new StringBuffer();

		if (!CollectionUtils.isEmpty(ossNickList) || !CollectionUtils.isEmpty(licenseNickList)) {
			resultSb.append("<p><b>" + getMessage("msg.oss.changed.by.system") + "</b></p>");
			if (!CollectionUtils.isEmpty(ossNickList)) {
				resultSb.append(CommonFunction.changeDataToTableFormat("oss", "", ossNickList, foldTable));
			}

			if (!CollectionUtils.isEmpty(licenseNickList)) {
				if (!CollectionUtils.isEmpty(ossNickList)) {
					resultSb.append("<br>");
				}
				resultSb.append(CommonFunction.changeDataToTableFormat("license", "", licenseNickList, foldTable));
			}
		}

		return resultSb.toString();
	}

	@SuppressWarnings({ "unchecked" })
	@Override
	public List<PartnerMaster> nickNameValidMessage(String prjId, String partnerId, List<OssComponents> thirdPartyData, String code) {
		ObjectMapper mapper = new ObjectMapper();
		
		List<ProjectIdentification> ossComponent = new ArrayList<>();
		int componentCount = 0;
		String convertListToJson = "";
		
		if (CollectionUtils.isNotEmpty(thirdPartyData)) {
			componentCount = thirdPartyData.size();
			try {
				convertListToJson = mapper.writeValueAsString(thirdPartyData);
				Type collectionType = new TypeToken<List<ProjectIdentification>>() {}.getType();
				ossComponent = (List<ProjectIdentification>) fromJson(convertListToJson, collectionType);
			} catch (Exception e) {
				log.error(e.getMessage(), e);
			}
		}
		
		List<PartnerMaster> thirdPartyList = new ArrayList<>();
		PartnerMaster partnerMaster = new PartnerMaster();
		partnerMaster.setPrjId(prjId);
		partnerMaster.setPartnerId(partnerId);
		partnerMaster.setComponentCount(String.valueOf(componentCount));
		thirdPartyList.add(partnerMaster);
		
		List<List<ProjectIdentification>> ossComponentLicense = CommonFunction.setOssComponentLicense(ossComponent, true);
		ossComponentLicense = CommonFunction.mergeGridAndSession(CommonFunction.makeSessionKey(loginUserName(), code, prjId), ossComponent, ossComponentLicense, CommonFunction.makeSessionReportKey(loginUserName(), code, prjId));
		
		String resultSb = makeNickNameValidResult(prjId, ossComponent, ossComponentLicense, true);
		if (!isEmpty(resultSb)) {
			putSessionObject(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.SESSION_KEY_NICKNAME_CHANGED, prjId, code), resultSb);
		}
		
		return thirdPartyList;
	}
	
	@Override
	public void registBom(String prjId, String merge, List<ProjectIdentification> projectIdentification, List<ProjectIdentification> checkGridBomList) {
		registBom(prjId, merge, projectIdentification, checkGridBomList, null, false, false);
	}
	
	@Override
	public void registBom(String prjId, String merge, List<ProjectIdentification> projectIdentification, List<ProjectIdentification> checkGridBomList, String copyPrjId, boolean isCopyConfirm, boolean isAndroid) {
		registBom(prjId, merge, projectIdentification, checkGridBomList, copyPrjId, isCopyConfirm, isAndroid, false);
	}
	
	@SuppressWarnings("unchecked")
	@Override
	@Transactional
	public void registBom(String prjId, String merge, List<ProjectIdentification> projectIdentification, List<ProjectIdentification> checkGridBomList, String copyPrjId, boolean isCopyConfirm, boolean isAndroid, boolean isPartner) {
        String standardCvssScore = String.valueOf(CoCodeManager.getCodeExpString(CoConstDef.CD_VULNERABILITY_MAILING_SCORE, CoConstDef.CD_VULNERABILITY_MAILING_SCORE_STANDARD));
        
        // 컴포넌트 삭제
        ProjectIdentification identification = new ProjectIdentification();
        ProjectIdentification paramBean = new ProjectIdentification();
        
        paramBean.setReferenceId(prjId);
        identification.setReferenceId(prjId);
        if (!isAndroid) {
            identification.setReferenceDiv(isPartner ? CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM : CoConstDef.CD_DTL_COMPONENT_ID_BOM);
        } else {
            identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
        }
        identification.setMerge(CoConstDef.FLAG_NO);
        paramBean.setReferenceDiv(identification.getReferenceDiv());
        
        List<OssComponents> componentId = projectMapper.selectComponentId(identification);
        List<ProjectIdentification> bomComponentsList = new ArrayList<>();
        
        // 기존 bom data get
        List<ProjectIdentification> bomList = (!isAndroid && !isPartner) ? projectMapper.selectBomList(identification) : projectMapper.selectOtherBomList(identification);
        List<String> adminCheckComponentIds = new ArrayList<>();
        Map<String, Vulnerability> securityDataMap = new HashMap<>();
        
        if (CollectionUtils.isNotEmpty(bomList)) {
            for (ProjectIdentification pi : bomList) {
                if (CoConstDef.FLAG_YES.equals(pi.getAdminCheckYn())) {
                    adminCheckComponentIds.add(pi.getRefComponentId());
                }
            }
            
            paramBean.setStandardScore(Float.valueOf(standardCvssScore));
            List<Vulnerability> securityDataList = projectMapper.selectMaxScoreSecurityListForProject(paramBean);
    		if (CollectionUtils.isNotEmpty(securityDataList)) {
				securityDataMap = securityDataList.stream()
								        .collect(Collectors.toMap(
    							            v -> (v.getOssName() + "_" + avoidNull(v.getOssVersion())).toUpperCase(),
    							            v -> v,
    							            (existing, replacement) -> {
    							            	double score1 = CommonFunction.isBigDecimal(existing.getCvssScore()) && !isEmpty(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
    							                double score2 = CommonFunction.isBigDecimal(replacement.getCvssScore()) && !isEmpty(replacement.getCvssScore()) ? Double.parseDouble(String.valueOf(replacement.getCvssScore())) : 0.0;
    							                return score1 >= score2 ? existing : replacement;
    							            }
    							        ));
    		}
            
        	List<OssComponents> osvVulnerabilityDataList = osvDataService.getSecurityVulnerabilityList(null, identification, prjId, 1, false);
            if (CollectionUtils.isNotEmpty(osvVulnerabilityDataList)) {
                for (OssComponents osvComp : osvVulnerabilityDataList) {
                    if ("Fixed".equalsIgnoreCase(osvComp.getVulnerabilityResolution())) {
                        continue;
                    }
                    
                    String mapKey = (osvComp.getOssName() + "_" + avoidNull(osvComp.getOssVersion())).toUpperCase();
                    
                    Vulnerability osvVuln = new Vulnerability();
                    osvVuln.setOssName(osvComp.getOssName());
                    osvVuln.setOssVersion(osvComp.getOssVersion());
                    osvVuln.setVersion(osvComp.getOssVersion());
                    osvVuln.setCveId(osvComp.getCveId());
                    osvVuln.setCvssScore(osvComp.getCvssScore());
                    osvVuln.setVulnerabilityResolution(osvComp.getVulnerabilityResolution());
                    
                    if (securityDataMap.containsKey(mapKey)) {
                        Vulnerability existing = securityDataMap.get(mapKey);
                        double score1 = !isEmpty(existing.getCvssScore()) && CommonFunction.isBigDecimal(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
                        double score2 = !isEmpty(osvVuln.getCvssScore()) && CommonFunction.isBigDecimal(osvVuln.getCvssScore()) ? Double.parseDouble(String.valueOf(osvVuln.getCvssScore())) : 0.0;
                        
                        if (score2 > score1) {
                            securityDataMap.put(mapKey, osvVuln);
                        }
                    } else {
                        securityDataMap.put(mapKey, osvVuln);
                    }
                }
            }
        }
        
        List<String> removeAdminCheckComponentIds = new ArrayList<>();
        for (ProjectIdentification bomGridData : checkGridBomList) {
            for (String refComponentId : bomGridData.getRefComponentId().split(",")) {
                removeAdminCheckComponentIds.add(refComponentId.trim());
            }
        }
        if (!removeAdminCheckComponentIds.isEmpty()) {
            adminCheckComponentIds.removeAll(removeAdminCheckComponentIds);
        }
        if (!removeAdminCheckComponentIds.isEmpty()) {
            adminCheckComponentIds.removeAll(removeAdminCheckComponentIds);
        }
        
        paramBean.setMerge(merge);
        paramBean.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);
        paramBean.setSaveBomFlag(CoConstDef.FLAG_YES);
        Map<String, Object> mergeListMap = getIdentificationGridList(paramBean);
        if (mergeListMap != null && mergeListMap.get("rows") != null) {
            if (isCopyConfirm) {
                ProjectIdentification param = new ProjectIdentification();
                param.setReferenceId(copyPrjId);
                param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
                param.setMerge(CoConstDef.FLAG_NO);
                Map<String, Object> copyTargetbomList = getIdentificationGridList(param);
                
                if (copyTargetbomList != null && copyTargetbomList.get("rows") != null && projectIdentification.isEmpty()) {
                    projectIdentification = (List<ProjectIdentification>) copyTargetbomList.get("rows");
                }
            }
            
            List<ProjectIdentification> registBomList = (mergeListMap != null) ? (List<ProjectIdentification>) mergeListMap.get("rows") : null;
            if (CollectionUtils.isNotEmpty(registBomList)) {
            	for (ProjectIdentification bean : registBomList) {
                    bean.setRefDiv(bean.getReferenceDiv());
                    if (!isAndroid) {
                        if (!isPartner) {
                            bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
                        } else {
                            bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM);
                        }
                    } else {
                        bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
                    }
                    bean.setRefComponentId(bean.getComponentId());
                    if (adminCheckComponentIds.contains(bean.getRefComponentId())) {
                        bean.setAdminCheckYn(CoConstDef.FLAG_YES);
                    } else {
                        bean.setAdminCheckYn(CoConstDef.FLAG_NO);
                    }
                    bean.setPreObligationType(bean.getObligationType());
                    
                    String copyCheckKey = (bean.getRefDiv() + "_" + bean.getOssName() + "_" + bean.getOssVersion() + "_" + bean.getLicenseName()).toUpperCase();
                    
                    // 그리드 데이터 넣기
                    for (ProjectIdentification gridData : projectIdentification) {
                        String copyCheckKey2 = (gridData.getRefDiv() + "_" + gridData.getOssName() + "_" + gridData.getOssVersion() + "_" + gridData.getLicenseName()).toUpperCase();
                        
                        // merge 결과 (src/bat/3rd) 일시
                        if (copyCheckKey2.contains(copyCheckKey)){
                            bean.setMergePreDiv(gridData.getMergePreDiv());
                            
                            // BOM에 초기표시된 obligation을 초기 값으로 설정
                            // needs check의 경우만 화면에서 입력받는다.
                            if (CoConstDef.FLAG_YES.equals(gridData.getAdminCheckYn())) {
                                bean.setAdminCheckYn(gridData.getAdminCheckYn());
                                
                                if (isCopyConfirm) {
                                    bean.setPreObligationType(gridData.getPreObligationType());
                                    bean.setObligationType(gridData.getObligationType());
                                } else {
                                    if (CoConstDef.FLAG_NO.equals(gridData.getNotify()) && CoConstDef.FLAG_YES.equals(gridData.getSource())) {
                                        bean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY);
                                    } else if (CoConstDef.FLAG_YES.equals(gridData.getSource())) {
                                        bean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE);
                                    } else if (CoConstDef.FLAG_YES.equals(gridData.getNotify())) {
                                        bean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_NOTICE);
                                    } else if (CoConstDef.FLAG_NO.equals(gridData.getNotify()) && CoConstDef.FLAG_NO.equals(gridData.getSource())) {
                                        bean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK_SELECTED);
                                    }
                                }
                                
                                bean.setDownloadLocation(gridData.getDownloadLocation());
                                bean.setHomepage(gridData.getHomepage());
                                bean.setCopyrightText(gridData.getCopyrightText());
                            }
                            
                            break;
                        }
                    }
                    
                    bean = CommonFunction.findOssIdAndName(bean);
                    
                    if (!isEmpty(bean.getCopyrightText())) {
                        String[] copyrights = bean.getCopyrightText().split("\\|");
                        String copyrightText  = Arrays.stream(copyrights).distinct().collect(Collectors.joining("\n"));
                        bean.setCopyrightText(copyrightText);
                    }
                    
                    // 컴포넌트 마스터 인서트
                    List<OssComponentsLicense> licenseList = CommonFunction.findOssLicenseIdAndName(bean.getOssId(), bean.getOssComponentsLicenseList());
                    bean.setOssComponentsLicenseList(licenseList);
                    bomComponentsList.add(bean);
                }
            }
        }
        
        // 기존 bom 정보를 모두 물리삭제하고 다시 등록한다.
        if (CollectionUtils.isNotEmpty(componentId)) {
            projectMapper.resetOssComponentsAndLicense(identification.getReferenceId(), identification.getReferenceDiv());
        }
        
        boolean hasNewBomData = false;
        if (CollectionUtils.isNotEmpty(bomComponentsList)) {
        	hasNewBomData = true;
        	Project param = new Project();
        	param.setReferenceId(prjId);
        	param.setReferenceDiv(identification.getReferenceDiv());
            registBomComponents(bomComponentsList, param);
        }
        
        if (!isPartner) {
            // identification 대상이 없이 처음 저장하는 경우
            final Project _tempPrjInfo = projectMapper.selectProjectMaster2(prjId);
            
            if (isEmpty(_tempPrjInfo.getIdentificationStatus())) {
                _tempPrjInfo.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
                
                projectMapper.updateIdentifcationProgress(_tempPrjInfo);
            }
        }
        
        Map<String, Vulnerability> targetSecurityDataMap = new HashMap<>();
        if (hasNewBomData) {
        	paramBean.setStandardScore(Float.valueOf(standardCvssScore));
            List<Vulnerability> securityDataList = projectMapper.selectMaxScoreSecurityListForProject(paramBean);
    		if (CollectionUtils.isNotEmpty(securityDataList)) {
				targetSecurityDataMap = securityDataList.stream()
								        .collect(Collectors.toMap(
    							            v -> (v.getOssName() + "_" + avoidNull(v.getOssVersion())).toUpperCase(),
    							            v -> v,
    							            (existing, replacement) -> {
    							            	double score1 = CommonFunction.isBigDecimal(existing.getCvssScore()) && !isEmpty(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
    							                double score2 = CommonFunction.isBigDecimal(replacement.getCvssScore()) && !isEmpty(replacement.getCvssScore()) ? Double.parseDouble(String.valueOf(replacement.getCvssScore())) : 0.0;
    							                return score1 >= score2 ? existing : replacement;
    							            }
    							        ));
    		}
    		
    		List<OssComponents> osvVulnerabilityDataList = osvDataService.getSecurityVulnerabilityList(null, identification, prjId, 1, false);
            if (CollectionUtils.isNotEmpty(osvVulnerabilityDataList)) {
                for (OssComponents osvComp : osvVulnerabilityDataList) {
                    if ("Fixed".equalsIgnoreCase(osvComp.getVulnerabilityResolution())) {
                        continue;
                    }
                    
                    String mapKey = (osvComp.getOssName() + "_" + avoidNull(osvComp.getOssVersion())).toUpperCase();
                    
                    Vulnerability osvVuln = new Vulnerability();
                    osvVuln.setOssName(osvComp.getOssName());
                    osvVuln.setOssVersion(osvComp.getOssVersion());
                    osvVuln.setVersion(osvComp.getOssVersion());
                    osvVuln.setCveId(osvComp.getCveId());
                    osvVuln.setCvssScore(osvComp.getCvssScore());
                    osvVuln.setVulnerabilityResolution(osvComp.getVulnerabilityResolution());
                    
                    if (targetSecurityDataMap.containsKey(mapKey)) {
                        Vulnerability existing = targetSecurityDataMap.get(mapKey);
                        double score1 = CommonFunction.isBigDecimal(existing.getCvssScore()) && !isEmpty(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
                        double score2 = CommonFunction.isBigDecimal(osvVuln.getCvssScore()) && !isEmpty(osvVuln.getCvssScore()) ? Double.parseDouble(String.valueOf(osvVuln.getCvssScore())) : 0.0;
                        
                        if (score2 > score1) {
                        	targetSecurityDataMap.put(mapKey, osvVuln);
                        }
                    } else {
                    	targetSecurityDataMap.put(mapKey, osvVuln);
                    }
                }
            }
        }
        
        String securityComment = "";
        if (MapUtils.isNotEmpty(securityDataMap) && MapUtils.isNotEmpty(targetSecurityDataMap)) {
        	final Map<String, Vulnerability> existsSecurityDataMap = securityDataMap;
        	final Map<String, Vulnerability> existsTargetSecurityDataMap = targetSecurityDataMap;
        	
        	Map<String, Vulnerability> uniqueSecurityMap = securityDataMap.entrySet().stream()
															.filter(entry -> !existsTargetSecurityDataMap.containsKey(entry.getKey()))
															.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        	
        	Map<String, Vulnerability> uniqueTargetSecurityMap = targetSecurityDataMap.entrySet().stream()
																    .filter(entry -> !existsSecurityDataMap.containsKey(entry.getKey()))
																    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        	
        	if (MapUtils.isNotEmpty(uniqueTargetSecurityMap)) {
                securityComment += "<p><strong>Added vulnerabilities from Identification</strong>";
                for (Vulnerability vuln : uniqueTargetSecurityMap.values()) {
                    securityComment += "<br />" + vuln.getOssName() + " (" + avoidNull(vuln.getOssVersion(), "N/A") + ")";
                }
            }
            
        	if (MapUtils.isNotEmpty(uniqueSecurityMap)) {
                if (!securityComment.isEmpty()) {
                	securityComment += "<br /><br />";
                }
                securityComment += "<p><strong>Deleted vulnerabilities from Identification</strong>";
                for (Vulnerability vuln : uniqueSecurityMap.values()) {
                    securityComment += "<br />" + vuln.getOssName() + " (" + avoidNull(vuln.getOssVersion(), "N/A") + ")";
                }               
            }
        } else if (MapUtils.isNotEmpty(targetSecurityDataMap)) {
        	securityComment += "<p><strong>Added vulnerabilities from Identification</strong>";
            for (Vulnerability vuln : targetSecurityDataMap.values()) {
                securityComment += "<br />" + vuln.getOssName() + " (" + avoidNull(vuln.getOssVersion(), "N/A") + ")";
            }
        } else if (MapUtils.isNotEmpty(securityDataMap)) {
        	securityComment += "<p><strong>Deleted vulnerabilities from Identification</strong>";
        	for (Vulnerability vuln : securityDataMap.values()) {
                securityComment += "<br />" + vuln.getOssName() + " (" + avoidNull(vuln.getOssVersion(), "N/A") + ")";
            }
        }
        
        if (!isEmpty(securityComment)) {
            securityComment += "</p>";
            
            CommentsHistory commHisBean = new CommentsHistory();
            commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_SECURITY_HIS);
            commHisBean.setReferenceId(prjId);
            commHisBean.setContents(securityComment);
            
            commentService.registComment(commHisBean, false);
        }
    }
	
	private void registBomComponents(List<ProjectIdentification> bomComponentsList, Project project) {
		List<OssComponentsLicense> bomComponentsLicenseList = new ArrayList<>();
		
		try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
            ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
            int ossComponentIdx = mapper.selectOssComponentMaxIdx(project);
            
            int saveCnt = 0;
            for (ProjectIdentification bean : bomComponentsList) {
            	bean.setComponentIdx(Integer.toString(ossComponentIdx++));
                mapper.registBomComponents(bean);
                if (++saveCnt >= 5000) {
                    sqlSession.flushStatements();
                    saveCnt = 0;
                }
            }
            
            if (saveCnt > 0) {
                sqlSession.flushStatements();
            }
            
            bomComponentsLicenseList.addAll(getInsertOssComponentLicenseList(bomComponentsList));
            
            saveCnt = 0;
            for (OssComponentsLicense bean : bomComponentsLicenseList) {
                mapper.registComponentLicense(bean);
                if (++saveCnt >= 5000) {
                    sqlSession.flushStatements();
                    saveCnt = 0;
                }
            }
            if (saveCnt > 0) {
                sqlSession.flushStatements();
            }
            
            sqlSession.commit();
        }
		
		bomComponentsList.clear();
		bomComponentsLicenseList.clear();
	}

	@Override
	public void checkProjectReviewer(Project project) {
		Project param = projectMapper.selectProjectMaster2(project.getPrjId());
		
		//review 상태로 변경시 reviewer가 설정되어 있지 않은 경우, reviewer도 업데이트 한다.
		if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(project.getIdentificationStatus())) {
			if (isEmpty(param.getReviewer())) {
				String ldapFlag = CoCodeManager.getCodeExpString(CoConstDef.CD_SYSTEM_SETTING, CoConstDef.CD_LDAP_USED_FLAG);
				List<T2Users> userList = userMapper.selectReviwer(ldapFlag);
				
				String loginUserName = param.getLoginUserName();
				param.setModifier(loginUserName);
				
				if (!isEmpty(loginUserName) && CollectionUtils.isNotEmpty(userList) && userList.stream().anyMatch(user -> loginUserName.equals(user.getUserId()))) {
					param.setReviewer(loginUserName);
				}
				
				projectMapper.updateReviewer(param);
				
				try {
					CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_REVIEWER_ADD);
					mailBean.setToIds(new String[] {param.getLoginUserName()});
					mailBean.setParamPrjId(project.getPrjId());
					
					CoMailManager.getInstance().sendMail(mailBean);
				} catch (Exception e) {
					log.error(e.getMessage(), e);
				}
			}
		}
	}
	
	@SuppressWarnings("unchecked")
	@Override
	@Transactional
	@CacheEvict(value="autocompleteProjectCache", allEntries=true)
	public Map<String, Object> updateProjectStatus(Project project, boolean isCopyConfirm, boolean isVerificationConfirm) throws Exception {
		Map<String, Object> resultMap = new HashMap<>();
		
		String commentDiv = isEmpty(project.getReferenceDiv()) ? CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS : project.getReferenceDiv();
		
		String userComment = project.getUserComment();
		String statusCode = project.getIdentificationStatus();
		
		if (isEmpty(statusCode)) {
			statusCode = project.getVerificationStatus();
		}
		
		String status = CoCodeManager.getCodeExpString(CoConstDef.CD_IDENTIFICATION_STATUS, statusCode);
		String mailType = null;
		log.info("statusCode : " + statusCode + "/  status : " + status);
		
		log.debug("PARAM: " + "identificationStatus="+project.getIdentificationStatus());
		log.debug("PARAM: " + "completeYn="+project.getCompleteYn());
		
		// Identification confirm시 validation check 수행
		if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_CONFIRM.equals(project.getIdentificationStatus())) {
			boolean isAndroidModel = false;
			boolean isNetworkRestriction = false;
			boolean hasSourceOss = false;
			boolean hasNotificationOss = false; 
			
			Map<String, Object> map = null;
			List<ProjectIdentification> rows = null;
			
			Project prjParam = new Project();
			prjParam.setPrjId(project.getPrjId());
			Project prjInfo = getProjectDetail(prjParam);
			boolean isSecurityOnlyProject = prjInfo != null
					&& CoConstDef.CD_DTL_NOTICE_TYPE_SECURITYONLY.equals(prjInfo.getDistributionType());
			
			// confirm 시 다시 DB Data를 가져와서 체크한다.
			ProjectIdentification param = new ProjectIdentification();
			param.setReferenceId(project.getPrjId());
			param.setMerge(CoConstDef.FLAG_NO);
			boolean androidCheckFlag = false;
			
			if (prjInfo != null
 					&& CoConstDef.FLAG_YES.equals(prjInfo.getAndroidFlag())
					&& !CoConstDef.FLAG_NO.equals(prjInfo.getIdentificationSubStatusAndroid())
					&& !CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA.equals(prjInfo.getIdentificationSubStatusAndroid())) {
				project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
				param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
				androidCheckFlag = true;
			} else {
				project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
				param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
			}
			
			map = getIdentificationGridList(param);
			
			if (map != null && map.containsKey("rows") && !((List<ProjectIdentification>) map.get("rows")).isEmpty()) {
				T2CoProjectValidator pv = new T2CoProjectValidator();
				map.replace("rows", setMergeGridData((List<ProjectIdentification>) map.get("rows")));
				pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_BOM_MERGE);
				pv.setAppendix("bomList", (List<ProjectIdentification>) map.get("rows"));
				rows = (List<ProjectIdentification>) map.get("rows");

				Map<String, String> restrictionMap = new HashMap<>();
				for (CoCodeDtl codeDtl : CoCodeManager.getCodeDtls(CoConstDef.CD_LICENSE_RESTRICTION)) {
					try {
						int level = Integer.parseInt(avoidNull(codeDtl.getCdSubNo(), "0"));
						if (level >= 4) {
							restrictionMap.put(
									avoidNull(codeDtl.getCdDtlNm()).trim().toUpperCase(),
									avoidNull(codeDtl.getCdDtlNm()).trim() + " : " + avoidNull(codeDtl.getCdDtlExp()).trim());
						}
					} catch (NumberFormatException e) {
						log.debug("Skip invalid restriction level. name: {}, level: {}", codeDtl.getCdDtlNm(), codeDtl.getCdSubNo());
					}
				}

				Map<String, String> matchedRestrictionMessageMap = new LinkedHashMap<>();
				for (ProjectIdentification _projectBean : rows) {
					String restrictionRaw = avoidNull(_projectBean.getRestriction());
					if (isEmpty(restrictionRaw)) {
						continue;
					}

					for (String restrictionName : restrictionRaw.split("[\\|\\r\\n]+")) {
						String restrictionKey = avoidNull(restrictionName).trim().toUpperCase();
						if (isEmpty(restrictionKey) || restrictionKey.matches("\\d+")) {
							continue;
						}

						if (restrictionMap.containsKey(restrictionKey)) {
							matchedRestrictionMessageMap.put(restrictionKey, restrictionMap.get(restrictionKey));
						}
					}
				}

				if(matchedRestrictionMessageMap.size() > 0) {
					userComment = avoidNull(userComment) + "<span style=\"color:red\"><b>Precautions for Use</b></br>"
							+ matchedRestrictionMessageMap.values().stream().collect(Collectors.joining("</br>")) + "</span></br>";
				}
				
				T2CoValidationResult vr = pv.validate(new HashMap<>());
				
				boolean isAdminCheck = false;
				if (map.containsKey("adminCheckList")) {
					isAdminCheck = vr.isAdminCheck((List<String>) map.get("adminCheckList"));
				}
				// return validator result
				if (!vr.isValid() && !isAdminCheck && !isSecurityOnlyProject) {
//					return makeJsonResponseHeader(vr.getValidMessageMap());
					resultMap.put("validMap", vr.getValidMessageMap());
					return resultMap;
				}
				
				if (androidCheckFlag) {
					isAndroidModel = true;
				}
				
				String networkRedistribution = CoCodeManager.getCodeString(CoConstDef.CD_LICENSE_RESTRICTION, CoConstDef.CD_LICENSE_NETWORK_RESTRICTION);
				
				for(ProjectIdentification _projectBean : (List<ProjectIdentification>) map.get("rows")) {
					if(hasSourceOss && hasNotificationOss && isNetworkRestriction) {
						break;
					}
					
					if(!hasNotificationOss) {
						if(!CoConstDef.FLAG_YES.equals(_projectBean.getExcludeYn()) && ("10".equals(_projectBean.getObligationType()) || "11".equals(_projectBean.getObligationType()) || "12".equals(_projectBean.getObligationType()) )) {
							hasNotificationOss = true;
						}
					}
					
					if(!hasSourceOss) {
						if("11".equals(_projectBean.getObligationType()) || "12".equals(_projectBean.getObligationType())){
							hasSourceOss = true;
						}
					}
					
					if(!isNetworkRestriction) {
						if(("10".equals(_projectBean.getObligationType()) || "11".equals(_projectBean.getObligationType()) || "12".equals(_projectBean.getObligationType())) && avoidNull(_projectBean.getRestriction()).toUpperCase().contains(networkRedistribution.toUpperCase())) {
							isNetworkRestriction = true;
						}
					}
				}
			}
			
			if (CoConstDef.FLAG_YES.equals(prjInfo.getNetworkServerType())) {
				if (!isNetworkRestriction) {
					project.setSkipPackageFlag(CoConstDef.FLAG_YES);
					project.setVerificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA);
					project.setDistributionStatus(CoConstDef.CD_DTL_DISTRIBUTE_STATUS_NA);
				}
			} else {
				if (CoConstDef.FLAG_YES.equals(avoidNull(prjInfo.getAndroidFlag()))) {
					project.setAndroidFlag(CoConstDef.FLAG_YES);
				} else if (!hasNotificationOss) {
					// Android model이 아니면서 bom 대상이 없는 경우
					// package, distribute를 N/A 처리한다.
					project.setSkipPackageFlag(CoConstDef.FLAG_YES);
					project.setVerificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA);
					project.setDistributionStatus(CoConstDef.CD_DTL_DISTRIBUTE_STATUS_NA);
				}
			}
			
			// Security Only는 Identification 단계까지만 진행한다.
			if (isSecurityOnlyProject) {
				project.setSkipPackageFlag(CoConstDef.FLAG_YES);
				project.setVerificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA);
				project.setDistributionStatus(CoConstDef.CD_DTL_DISTRIBUTE_STATUS_NA);
			}
			
			if (CoConstDef.CD_NOTICE_TYPE_NA.equals(prjInfo.getNoticeType())) {
				if (prjInfo.getDistributionType().equals(CoConstDef.CD_DTL_NOTICE_TYPE_CONTRIBUTION) || !hasSourceOss) {
					project.setSkipPackageFlag(CoConstDef.FLAG_YES);
					project.setVerificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA);
					project.setDistributionStatus(CoConstDef.CD_DTL_DISTRIBUTE_STATUS_NA);
				}
			}
			
			project.setModifier(project.getLoginUserName());
			updateProjectIdentificationConfirm(project, isCopyConfirm, isVerificationConfirm, rows);
			
			// network server 이면서 notice 생성 대상이 없을 경우
			if ( hasNotificationOss
					&& CoConstDef.FLAG_NO.equals(avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_DISTRIBUTION_TYPE,
							prjInfo.getDistributionType())).trim().toUpperCase())
					&& verificationService.checkNetworkServer(prjInfo.getPrjId()) ) {
				project.setSkipPackageFlag(CoConstDef.FLAG_YES);
				project.setVerificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA);
				project.setDistributionStatus(CoConstDef.CD_DTL_DISTRIBUTE_STATUS_NA);
				updateIdentificationConfirmSkipPackaing(project);
				
				hasNotificationOss = false;
			}

			// permissive로만 이루어져있고, notice type이 기본인 경우, 바로 packaging review상태로
			// 변경한다.
			if (isSecurityOnlyProject
					|| (!isAndroidModel && !hasNotificationOss) 
					|| (CoConstDef.FLAG_YES.equals(prjInfo.getNetworkServerType()) && !isNetworkRestriction) // Network service Only : yes 이지만 network restriction이 없는 case 
					|| (CoConstDef.CD_NOTICE_TYPE_NA.equals(prjInfo.getNoticeType()) && !hasSourceOss)) { // OSS Notice가 N/A이면서 packaging이 필요 없는 경우
				// do nothing
				mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_ONLY;
				if (CoConstDef.FLAG_YES.equals(prjInfo.getNetworkServerType()) && !isNetworkRestriction) {
					if (!isEmpty(avoidNull(userComment))) {
						userComment = avoidNull(userComment) + avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_NETWORK_SERVICE_ONLY));
					} else {
						userComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_NETWORK_SERVICE_ONLY));
					}
				} else {
					if (!isEmpty(avoidNull(userComment))) {
						userComment = avoidNull(userComment) + avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_ONLY));
					} else {
						userComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_ONLY));
					}
				}
			} else {
				String _tempComment;
				if(isAndroidModel) {
					mailType = CoConstDef.CD_MAIL_TYPE_BIN_PROJECT_IDENTIFICATION_CONF;
					_tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_BIN_PROJECT_IDENTIFICATION_CONF));
				} else {
					if(prjInfo.getDistributionType().equals(CoConstDef.CD_DTL_NOTICE_TYPE_CONTRIBUTION) && prjInfo.getNoticeType().equals(CoConstDef.CD_NOTICE_TYPE_NA)) {
						mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_ONLY;
						_tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_ONLY));
					} else {
						mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONF;
						_tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONF));
					}
				}
				userComment = avoidNull(userComment) + "<br />" + _tempComment;
			}
			verificationService.getReviewReportPdfFile(prjInfo.getPrjId());
			replaceOssComponentsSnapshots(param, rows, false);
			vulnerabilitySummaryEmailDispatcher(prjInfo, null);
		} else if (!isEmpty(project.getCompleteYn())) {
			// project complete 시
			updateProjectMaster(project);
			
			String _tempComment = "";
			
			if (CoConstDef.FLAG_YES.equals(project.getCompleteYn())) {
				_tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_COMPLETED));
				userComment =  avoidNull(userComment) + "<br />" + _tempComment;
			}
			
			// complete log 추가
			commentDiv = CoConstDef.CD_DTL_COMMENT_PROJECT_HIS;
			status = CoConstDef.FLAG_YES.equals(project.getCompleteYn()) ? "Completed" : "Reopened";
			
			// complete mail 발송
			mailType = CoConstDef.FLAG_YES.equals(project.getCompleteYn()) ? CoConstDef.CD_MAIL_TYPE_PROJECT_COMPLETED : CoConstDef.CD_MAIL_TYPE_PROJECT_REOPENED;
		} else if (!isEmpty(project.getDropYn())){
			// project drop 시
			updateProjectMaster(project);
			
			String _tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_DROPPED));
				userComment = avoidNull(userComment) + "<br />" + _tempComment;
			
			// complete log 추가
			commentDiv = CoConstDef.CD_DTL_COMMENT_PROJECT_HIS;
			status = "Dropped";
			
			// complete mail 발송
			mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_DROPPED;
		} else {
			boolean ignoreValidation = CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(project.getIdentificationStatus()) 
					|| CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REQUEST.equals(project.getVerificationStatus()) 
					|| CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(project.getVerificationStatus());
			boolean isIdentificationReject = false;
			boolean shouldSaveReReview = false;
			boolean isReopen = !isEmpty(project.getActionType()) && ("REOPEN").equals(project.getActionType()) ? true : false; 
			Project beforeInfo = getProjectDetail(project);
			
			// Identification
			// default -> request
			if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REQUEST.equals(project.getIdentificationStatus())
					&& !CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(beforeInfo.getIdentificationStatus())) {
				mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_REQ_REVIEW;
				
				// Admin 사용자의 경우 오류가 있어도 request review 가능하도록 수정
				if (CommonFunction.isAdmin()) {
					ignoreValidation = true;
				}
			} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS.equals(project.getIdentificationStatus())) {
				ignoreValidation = true;
				isIdentificationReject = true;
				
				if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REQUEST.equals(beforeInfo.getIdentificationStatus())) {
					// self reject
					mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_SELF_REJECT;
				} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(beforeInfo.getIdentificationStatus())) {
					// reject by review
					shouldSaveReReview = true;
					mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_REJECT;
				} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_CONFIRM.equals(beforeInfo.getIdentificationStatus())) {
					// confirm to review
					mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CANCELED_CONF;
				}
			} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REQUEST.equals(project.getVerificationStatus()) // Packaging
					&& !CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(beforeInfo.getVerificationStatus())) {
				mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_REQ_REVIEW;
				//ignoreValidation = true;
			} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS.equals(project.getVerificationStatus())) {
				ignoreValidation = true;
				
				if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REQUEST.equals(beforeInfo.getVerificationStatus())) {
					// self reject
					mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_SELF_REJECT;
				} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(beforeInfo.getVerificationStatus())) {
					// review -> reject
					mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_REJECT;
				} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_CONFIRM.equals(beforeInfo.getVerificationStatus())) {
					mailType = CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_CANCELED_CONF;
				}
			}
			
			Project prjParamBean = new Project();
			prjParamBean.setPrjId(project.getPrjId());
			
			// confirm 시 다시 DB Data를 가져와서 체크한다.
			ProjectIdentification param = new ProjectIdentification();
			param.setReferenceId(project.getPrjId());
			param.setMerge(CoConstDef.FLAG_NO);
			param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
			
			boolean hasIdentificationReview = false;
			if (!isEmpty(project.getIdentificationStatus()) && CoConstDef.CD_DTL_PROJECT_STATUS_REVIEW.equalsIgnoreCase(project.getIdentificationStatus())) {
				hasIdentificationReview = true;
			}
			
			Map<String, Object> map = null;
			List<ProjectIdentification> bomList = null;
			if (!isReopen && (shouldSaveReReview || hasIdentificationReview)) {
				map = getIdentificationGridList(param);
				if (map != null && map.containsKey("rows")) {
					bomList = (List<ProjectIdentification>) map.get("rows");
				} else {
					bomList = new ArrayList<>();
				}
				if (shouldSaveReReview) {
					replaceOssComponentsSnapshots(param, bomList, true);
				}
			}
			
			// 사용자가 reject하는 경우는 validation check 수행하지 않음
			if (!ignoreValidation) {
				if (MapUtils.isEmpty(map)) {
					map = getIdentificationGridList(param);
				}
				if (map != null && map.containsKey("rows") && !((List<ProjectIdentification>) map.get("rows")).isEmpty()) {
					T2CoProjectValidator pv = new T2CoProjectValidator();
					pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_BOM_MERGE);
					pv.setValidLevel(pv.VALID_LEVEL_REQUEST);
					pv.setAppendix("bomList", (List<ProjectIdentification>) map.get("rows"));

					T2CoValidationResult vr = pv.validate(new HashMap<>());
					// return validator result
					if (!vr.isValid()) {
						if (!vr.isDiff()) {
							resultMap.put("diffMap", vr.getDiffMessageMap(true));
						}
						resultMap.put("validMap", vr.getValidMessageMap());
						return resultMap;
					}
				}
				
				Project prjInfo = null;
				
				{
					// ANDROID PROJECT인 경우
					Project prjParam = new Project();
					prjParam.setPrjId(project.getPrjId());
					prjInfo = getProjectDetail(prjParam);
					
					if (CoConstDef.FLAG_YES.equals(prjInfo.getAndroidFlag())
							&& !CoConstDef.FLAG_NO.equals(prjInfo.getIdentificationSubStatusAndroid())
							&& !CoConstDef.CD_DTL_IDENTIFICATION_STATUS_NA.equals(prjInfo.getIdentificationSubStatusAndroid())) {
						param = new ProjectIdentification();
						param.setReferenceId(project.getPrjId());
						param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID);
						map = getIdentificationGridList(param);

						if (map != null && map.containsKey("mainData")
								&& !((List<ProjectIdentification>) map.get("mainData")).isEmpty()) {
							T2CoProjectValidator pv = new T2CoProjectValidator();
							pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_ANDROID);

							pv.setAppendix("mainList", (List<ProjectIdentification>) map.get("mainData"));
							pv.setAppendix("subListMap", (Map<String, List<ProjectIdentification>>) map.get("subData"));
							T2CoValidationResult vr = pv.validate(new HashMap<>());
							
							// return validator result
							if (!vr.isValid()) {
//								return makeJsonResponseHeader(false, getMessage("msg.project.android.valid"));
								resultMap.put("androidMessage", getMessage("msg.project.android.valid"));
								return resultMap;
							}
						}
					}
				}			
			}
			
			project.setModifier(project.getLoginUserName());
			project.setModifiedDate(project.getCreatedDate());
			
			if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(project.getIdentificationStatus())) {
				checkProjectReviewer(project);
			}
			
			projectMapper.updateProjectMaster(project);
			
			if (!isEmpty(project.getVerificationStatus())) {
				OssNotice ossNotice = null;
				if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_REVIEW.equals(project.getVerificationStatus())) {
					ossNotice = verificationService.selectOssNoticeOne(project.getPrjId());
					if (ossNotice != null) {
						ossNotice.setEditNoticeYn(project.getEditNoticeYn());
						if (CoConstDef.FLAG_YES.equals(avoidNull(project.getWithoutVerifyYn()))) {
							ossNotice.setWithoutVerifyYn(CoConstDef.FLAG_YES);
						}
						verificationService.registOssNotice(ossNotice);
					}
				} else if (CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS.equals(project.getVerificationStatus())) {
					ossNotice = new OssNotice();
					ossNotice.setPrjId(project.getPrjId());
					ossNotice.setWithoutVerifyYn(null);
					projectMapper.updateWithoutVerifyYn(ossNotice);
				}
				
				if (project.getNoticeFileFormat() != null) {
					List<String> noticeFileFormatList = Arrays.asList(project.getNoticeFileFormat());
					setNoticeFileFormat(project, noticeFileFormatList);
				}
				
				verificationService.updateProjectAllowDownloadBitFlag(project);
			}
			
			if (isIdentificationReject) {
				deleteStatisticsMostUsedInfo(project);
			}
			
			if (!isReopen && hasIdentificationReview) {
				if (commentService.checkStatusCommentsHistory(param.getReferenceId(), "prj", CoCodeManager.getCodeExpString(CoConstDef.CD_IDENTIFICATION_STATUS, CoConstDef.CD_DTL_PROJECT_STATUS_PROGRESS)) > 0) {
					sbomComparisonService(param, bomList);
				}
			}
		}
		
		resultMap.put("mailType", mailType);
		resultMap.put("userComment", userComment);
		resultMap.put("commentDiv", commentDiv);
		resultMap.put("status", status);
		
		return resultMap;
	}
	
	@SuppressWarnings("unchecked")
	@Override
	@Transactional(rollbackFor = Exception.class)
	public void updateProjectIdentificationConfirm(Project project, boolean isCopyConfirm, boolean isVerificationConfirm, List<ProjectIdentification> rows) {
		if (CollectionUtils.isEmpty(rows)) {
			ProjectIdentification param = new ProjectIdentification();
			param.setReferenceId(project.getPrjId());
			param.setReferenceDiv(project.getReferenceDiv());
			param.setMerge(CoConstDef.FLAG_NO);
			Map<String, Object> map = getIdentificationGridList(param);
			if (map != null && map.containsKey("rows") && !((List<ProjectIdentification>) map.get("rows")).isEmpty()) {
				rows = (List<ProjectIdentification>) map.get("rows");
			}
		}
		
		updateComponentsCopyrightBatch(rows);
		
		// oss id 등록
		projectMapper.updateComponentsOssId(project);
		// downlaod location, homepage등 master 정보로 치환
		projectMapper.updateComponentsOssInfo(project);
		// license id 등록
		projectMapper.updateComponentsLicenseId(project);
		// license id 등록 이후에 license text, copyright 정보를 confirm 시점에 oss master에 등록되어 있는 기준 정보로 업데이트 한다.
		projectMapper.updateComponentsLicenseInfo(project);
		// 상태 변경 (packaging, distribute 초기와 작업이 있기 때문에 공통 service를 사용하지 않고 confirm인 경우만 별도로 추가)
		projectMapper.updateIdentificationConfirm(project);
		
		// Identification confirm시 OSS가 등록되지 않은 Tab에 대해서는 N/A 처리
		projectMapper.updateProjectStatusWithComplete(project);
		
		// packaging 이루 부터는 reference_div = "50" 만 참조할 수 있도록 confirm 단계에서 대상 notice 대상 data를 모두 50번으로 copy한다.
		// 기존에 등록된  data가 있을 수 있기 때문에 삭제 후 등록
		{
			// 기존에 등록되어 있는 data를 삭제하기 전에 path정보를 다시 매핑해주기 위해서 verify 대상 정보를 취득한다.
			List<OssComponents> oldPackagingList = verificationService.getVerifyOssList(project);
			Map<String, OssComponents> oldPackageInfoMap = new HashMap<>();
			
			if (CollectionUtils.isNotEmpty(oldPackagingList)) {
				// key value 형식으로
				// key = ref + oss name + oss version + license name
				for (OssComponents oldBean : oldPackagingList) {
					if (!isEmpty(oldBean.getFilePath())) {
						String key = (oldBean.getReferenceDiv() + "|" + oldBean.getOssName() + "|" + avoidNull(oldBean.getOssVersion()) + "|" + oldBean.getLicenseName()).toUpperCase();
						
						oldPackageInfoMap.put(key, oldBean);
					}
				}
			}
			
			// 1) packaging components delete 처리
//			ProjectIdentification delParam = new ProjectIdentification();
//			delParam.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PACKAGING);
//			delParam.setReferenceId(project.getPrjId());
//			List<OssComponents> componentId = projectMapper.selectComponentId(delParam);
//			
//			for (int i = 0; i < componentId.size(); i++) {
//				projectMapper.deleteOssComponentsLicense(componentId.get(i));
//			}
//			
//			projectMapper.deleteOssComponents(delParam);
			projectMapper.resetOssComponentsAndLicense(project.getPrjId(), CoConstDef.CD_DTL_COMPONENT_PACKAGING);
			
			// 2) get bom list
			ProjectIdentification bomParam = new ProjectIdentification();
			bomParam.setReferenceId(project.getPrjId());
			bomParam.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);
			bomParam.setMerge(CoConstDef.FLAG_NO);
			bomParam.setNoticeFlag(CoConstDef.FLAG_YES); // notice 대상만 추출한다. (obligation type이 10, 11)
			bomParam.setSaveBomFlag(CoConstDef.FLAG_YES);
			bomParam.setBomWithAndroidFlag(project.getAndroidFlag()); // android Project
			
			List<ProjectIdentification> bomList = null;
			Comparator<ProjectIdentification> compare = null;
			
			if (!CoConstDef.FLAG_YES.equals(avoidNull(project.getAndroidFlag()))) {
				bomParam.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
				bomList = projectMapper.selectBomList(bomParam);
				compare = Comparator.comparing(ProjectIdentification::getLicenseTypeIdx)
						.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getOssVersion, (str1, str2) -> str2.compareTo(str1))
						.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder())
						.thenComparing(ProjectIdentification::getMergeOrder);
			} else {
				project.setNoticeType(CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED);
				bomParam.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
				bomList = projectMapper.selectOtherBomList(bomParam);
				compare = Comparator.comparing(ProjectIdentification::getLicenseTypeIdx)
						.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getOssVersion, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
						.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
						.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder());
			}
			bomList.sort(compare);
			
			// 일괄 등록을 위해 대상 data의 component id 만 추출한다.
			List<String> groupingList = new ArrayList<>(); // 불필요한 row (중복) 는 미등록
			List<String> componentList = new ArrayList<>();
			
			if (bomList != null) {
				for (ProjectIdentification bean : bomList) {
					if (groupingList.contains(bean.getGroupingColumn())) {
						continue;
					}
					
					if (CoConstDef.FLAG_YES.equals(bean.getAdminCheckYn()) 
							&& (CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE.equals(bean.getObligationType()) 
									|| CoConstDef.CD_DTL_OBLIGATION_NOTICE.equals(bean.getObligationType()) 
									|| CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY.equals(bean.getObligationType()))) {
						componentList.add(bean.getComponentId()+"-"+bean.getAdminCheckYn());
					} else {
						componentList.add(bean.getComponentId());
					}
				}
			}
			
			// 안드로이드 모델인 경우 없을 수도 있음
			if (!CoConstDef.FLAG_YES.equals(avoidNull(project.getSkipPackageFlag())) && !componentList.isEmpty()) {
				List<ProjectIdentification> copyComponents = new ArrayList<>();
				for (String refComponentId : componentList) {
					ProjectIdentification copyParam = new ProjectIdentification();
					copyParam.setReferenceId(project.getPrjId());
					copyParam.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PACKAGING);
					copyParam.setExcludeYn(CoConstDef.FLAG_NO);
					
					if (refComponentId.contains("-")) {
						String[] ids = refComponentId.split("-");
						copyParam.setRefComponentId(ids[0]);
						copyParam.setAdminCheckYn(ids[1]);
					} else {
						copyParam.setRefComponentId(refComponentId);
					}
					copyComponents.add(copyParam);
				}
				
				copyPackagingComponents(copyComponents, project.getPrjId());
			}
			
			if (MapUtils.isNotEmpty(oldPackageInfoMap)) {
				List<OssComponents> afterPackagingList = verificationService.getVerifyOssList(project);
				
				if (CollectionUtils.isNotEmpty(afterPackagingList)) {
					// key value 형식으로
					// key = ref + oss name + oss version + license name
					for (OssComponents newBean : afterPackagingList) {
						String key = (newBean.getReferenceDiv() + "|" + newBean.getOssName() + "|" + avoidNull(newBean.getOssVersion()) + "|" + newBean.getLicenseName()).toUpperCase();
						
						if (oldPackageInfoMap.containsKey(key)) {
							newBean.setFilePath(oldPackageInfoMap.get(key).getFilePath());
							projectMapper.updateFilePath(newBean);
						}
					}
				}
			}
			
			if (isCopyConfirm) {
				Project paramBean = new Project();
				paramBean.setPrjId(project.getCopyPrjId());
				paramBean.setNoticeType(project.getNoticeType());
				
				Map<String, OssComponents> copiedPackageInfoMap = new HashMap<>();
				List<OssComponents> copiedPackagingList = verificationService.getVerifyOssList(paramBean);
				if (CollectionUtils.isNotEmpty(copiedPackagingList)) {
					for (OssComponents copyBean : copiedPackagingList) {
						if (!isEmpty(copyBean.getFilePath())) {
							String key = (copyBean.getReferenceDiv() + "|" + copyBean.getOssName() + "|" + avoidNull(copyBean.getOssVersion()) + "|" + copyBean.getLicenseName()).toUpperCase();
							
							copiedPackageInfoMap.put(key, copyBean);
						}
					}
				}
				
				List<OssComponents> afterPackagingList = verificationService.getVerifyOssList(project);
				if (CollectionUtils.isNotEmpty(afterPackagingList)) {
					for (OssComponents newBean : afterPackagingList) {
						String key = (newBean.getReferenceDiv() + "|" + newBean.getOssName() + "|" + avoidNull(newBean.getOssVersion()) + "|" + newBean.getLicenseName()).toUpperCase();
						
						if (copiedPackageInfoMap.containsKey(key)) {
							newBean.setFilePath(copiedPackageInfoMap.get(key).getFilePath());
							if (isVerificationConfirm) {
								newBean.setVerifyFileCount(copiedPackageInfoMap.get(key).getVerifyFileCount());
								projectMapper.updateFilePathWithFileCount(newBean);
							} else {
								projectMapper.updateFilePath(newBean);
							}
						}
					}
				}
			}
			
			// StatisticsMostUsed > OssInfo INSERT
			projectMapper.insertStatisticsMostUsedOssInfo(project);
			
			// StatisticsMostUsed > LicenseInfo INSERT
			projectMapper.insertStatisticsMostUsedLicenseInfo(project);
		}
	}

	private void copyPackagingComponents(List<ProjectIdentification> copyComponents, String prjId) {
		try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
			try {
				ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
	            
	            Project param = new Project();
	            param.setReferenceId(prjId);
	    		param.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PACKAGING);
	    		int componentIdx = projectMapper.selectOssComponentMaxIdx(param);
	            
	            List<String> refIds = copyComponents.stream().map(ProjectIdentification::getRefComponentId).collect(Collectors.toList());
	            List<String> refComponentIds = copyComponents.stream().filter(e -> !CoConstDef.FLAG_YES.equals(avoidNull(e.getAdminCheckYn()))).map(ProjectIdentification::getRefComponentId).collect(Collectors.toList());
	            List<String> refComponentIdsAdmin = copyComponents.stream().filter(e -> CoConstDef.FLAG_YES.equals(avoidNull(e.getAdminCheckYn()))).map(ProjectIdentification::getRefComponentId).collect(Collectors.toList());
	            List<ProjectIdentification> sources = mapper.selectOssComponentsCopyList(refIds);
	            
	            List<OssComponents> copyComponentsList = new ArrayList<>();
	            if (CollectionUtils.isNotEmpty(refComponentIds)) {
	            	List<OssComponents> results = mapper.selectOssComponentsLicenseCopyList(refComponentIds, CoConstDef.FLAG_NO);
	                if (CollectionUtils.isNotEmpty(results)) {
	                	copyComponentsList.addAll(results);
	                }
	            }
	            if (CollectionUtils.isNotEmpty(refComponentIdsAdmin)) {
	            	List<OssComponents> copyComponentsList2 = mapper.selectOssComponentsLicenseCopyList(refComponentIdsAdmin, CoConstDef.FLAG_YES);
	            	if (CollectionUtils.isNotEmpty(copyComponentsList2)) {
		            	copyComponentsList.addAll(copyComponentsList2);
		            }
	            }
	            copyComponentsList.sort(Comparator.comparing(OssComponents::getComponentLicenseId));
	            
	            Map<String, ProjectIdentification> sourceMap = sources.stream().collect(Collectors.toMap(ProjectIdentification::getComponentId, Function.identity(), (existing, replacement) -> existing));
	            
	            int saveCnt = 0;
	            for (ProjectIdentification bean : copyComponents) {
	            	ProjectIdentification source = sourceMap.get(bean.getRefComponentId());
	            	
	            	if (source != null) {
	            		bean.setComponentIdx(String.valueOf(componentIdx));
	            		bean.setOssId(source.getOssId());
	            		bean.setOssName(source.getOssName());
	            		bean.setOssVersion(source.getOssVersion());
	            		bean.setDownloadLocation(source.getDownloadLocation());
	            		bean.setHomepage(source.getHomepage());
	            		bean.setFilePath(source.getFilePath());
	            		bean.setCopyright(source.getCopyright());
	            		bean.setObligationType(source.getObligationType());
	            		bean.setBinaryName(source.getBinaryName());
	            		bean.setBinarySize(source.getBinarySize());
	            		bean.setBinaryNotice(source.getBinaryNotice());
	            		bean.setRefDiv(source.getRefDiv());
	            		bean.setObligationType(source.getObligationType());
	            		bean.setRefOssName(source.getRefOssName());
	            		bean.setPackageUrl(source.getPackageUrl());
	            	}
	            	
	            	mapper.insertProjectIdentificationCopy(bean);
	            	componentIdx++;
	            	
	            	if (++saveCnt % 1000 == 0) {
	                    sqlSession.flushStatements();
	                }
	            }
	            if (saveCnt > 0) {
	            	sqlSession.flushStatements();
	            }
	            
	            Map<String, String> refToComponentMap = copyComponents.stream().collect(Collectors.toMap(ProjectIdentification::getRefComponentId, ProjectIdentification::getComponentId, (existing, replacement) -> existing));
	            
	            saveCnt = 0;
	            for (OssComponents bean : copyComponentsList) {
	            	bean.setComponentId(refToComponentMap.get(bean.getRefComponentId()));
	            	mapper.insertOssComponentsLicenseCopy2(bean);
	            	if (++saveCnt % 1000 == 0) {
	                    sqlSession.flushStatements();
	                }
	            }
	            if (saveCnt > 0) {
		            sqlSession.flushStatements();
	            }
	            sqlSession.commit();
			} catch (Exception e) {
				sqlSession.rollback();
	            log.error("Error occurred during Project Identification Confirm batch process: ", e);
	            throw e;
	        }
        }
	}

	private void updateComponentsCopyrightBatch(List<ProjectIdentification> rows) {
		if (CollectionUtils.isNotEmpty(rows)) {
			rows.forEach(bean -> {
				OssMaster oss = CoCodeManager.OSS_INFO_BY_ID.get(bean.getOssId());
				
				String baseCopyright = "";
			    String addedCopyright = null;
				
			    if (oss != null) {
			        baseCopyright = avoidNull(oss.getCopyright());
			        addedCopyright = findAddedOssCopyright(oss, bean.getLicenseId(), bean.getOssCopyright());
			    } else {
			        addedCopyright = bean.getCopyrightText();
			    }

			    if (!isEmpty(addedCopyright)) {
			        StringBuilder sb = new StringBuilder(baseCopyright);
			        if (!isEmpty(baseCopyright)) {
			            sb.append('\n');
			        }
			        sb.append(addedCopyright);
			        bean.setCopyrightText(sb.toString());
			    } else {
			        bean.setCopyrightText(baseCopyright);
			    }
			});
			
			try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
				try {
					ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
		            int saveCnt = 0;
		            for (ProjectIdentification bean : rows) {
		                mapper.updateComponentsCopyrightInfo(bean);
		                if (++saveCnt % 1000 == 0) {
		                    sqlSession.flushStatements();
		                    saveCnt = 0;
		                }
		            }
		            if (saveCnt > 0) {
		                sqlSession.flushStatements();
		            }
		            sqlSession.commit();
				} catch (Exception e) {
					sqlSession.rollback();
		        	log.error("Failed to update project identification info (Batch processing failed)", e);
		        	throw e;
				}
	        }
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	public void vulnerabilitySummaryEmailDispatcher(Project prjInfo, String lang) {
		Project project = new Project();
		project.setPrjId(prjInfo.getPrjId());
		
		Map<String, Object> paramMap = new HashMap<>();
		Map<String, Object> securityMap = getSecurityGridList(project);
		
		List<OssComponents> needToResolveList = (List<OssComponents>) securityMap.get("totalList");
		List<OssComponents> fullDiscoveredList = (List<OssComponents>) securityMap.get("fullDiscoveredList");
		
		paramMap.put("isVulnerable", false);
		paramMap.put("isBelowThreshold", false);
		paramMap.put("isSafe", false);
		
		if (CollectionUtils.isNotEmpty(needToResolveList)) {
			boolean allFixed = needToResolveList.stream().allMatch(item -> "Fixed".equalsIgnoreCase(item.getVulnerabilityResolution()));
			if (!allFixed) {
				paramMap.put("isVulnerable", true);
			} else {
				paramMap.put("isBelowThreshold", true);
			}
		} else if (CollectionUtils.isNotEmpty(fullDiscoveredList)) {
			paramMap.put("isBelowThreshold", true);
		} else {
			paramMap.put("isSafe", true);
		}
		
		if (securityMap.containsKey("overviewData")) {
			Map<String, Object> overViewData = (Map<String, Object>) securityMap.get("overviewData");
			if (overViewData.containsKey("vulnScoreByOssVersion")) {
				Map<String, Map<String, Object>> vulnScoreByOssVersion = (Map<String, Map<String, Object>>) overViewData.get("vulnScoreByOssVersion");
				paramMap.put("security_oss_info", vulnScoreByOssVersion);
			}
		}
		
		if (securityMap.containsKey("msg")) {
			String msg = String.valueOf(securityMap.get("msg"));

		    String domain = CommonFunction.emptyCheckProperty("server.domain", "https://enterprise.fosslight.org");
		    Pattern pattern = Pattern.compile("<span[^>]*onclick=\"overview\\.vulnDetailPopup\\('([^']*)',\\s*''\\s*,\\s*''\\s*,\\s*1\\);\"[^>]*>(.*?)</span>");

		    Matcher matcher = pattern.matcher(msg);
		    StringBuffer sb = new StringBuffer();

		    while (matcher.find()) {
		        String ossName = matcher.group(1);
		        String text = matcher.group(2);

		        String linkUrl = domain
		                + "/vulnerability/vulnpopup"
		                + "?prjId=" + prjInfo.getPrjId()
		                + "&ossName=" + URLEncoder.encode(ossName, StandardCharsets.UTF_8)
		                + "&ossVersion="
		                + "&vulnType="
		                + "&range=";

		        String replacement = "<a href=\"" + linkUrl + "\" style=\"color: blue;\" target=\"_blank\">" + text + "</a>";
		        matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
		    }

		    matcher.appendTail(sb);
		    paramMap.put("message", sb.toString());
		}
		
		String securityExcelId = ExcelDownLoadUtil.generateSecurityExcelId(securityMap, prjInfo, "fullDiscovered", lang);
		T2File attachFile = fileService.selectFileInfo(securityExcelId);
		if (attachFile != null) {
			paramMap.put("attachFile", attachFile);
		}
		
		if (!isEmpty(CommonFunction.getProperty("fosslight.suffix"))) {
			paramMap.put("suffix", CoConstDef.FLAG_YES);
		}
		
		CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_CONFIRMED_VULNERABILITY_SUMMARY);
		mailBean.setParamPrjId(prjInfo.getPrjId());
		mailBean.setParamMap(paramMap);
		CoMailManager.getInstance().sendMail(mailBean);
	}
	
	@Override
	public void updateIdentificationConfirmSkipPackaing(Project project) {
		projectMapper.updateIdentificationConfirm(project);
	}

	@Override
	public void updateProjectMaster(Project project) {
		projectMapper.updateProjectMaster(project);
		
		if (CoConstDef.FLAG_YES.equals(project.getCompleteYn())) {
			projectMapper.updateProjectStatusWithComplete(project);
		}
	}

	@Override
	public List<Project> getModelListExcel(Project project) {
		String prjId = project.getPrjId();
		List<Project> modelList = projectMapper.selectModelList(prjId);
		
		return modelList;
	}

	@Transactional
	@Override
	public void registReadmeContent(Project project) {
		projectMapper.updateReadmeContent(project);
	}

	@Override
	public Map<String, Object> getPartnerList(PartnerMaster partnerMaster) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		int records = 0;
		List<PartnerMaster> list = new ArrayList<PartnerMaster>();
		partnerMaster.setStatus("CONF");
		
		if ("ROLE_USER".equals(partnerMaster.getLoginUserRole())){
			records = partnerMapper.selectPartnerMasterTotalCountUser(partnerMaster);
			partnerMaster.setTotListSize(records);
			list = partnerMapper.selectPartnerListUser(partnerMaster);
		}else{
			records = partnerMapper.selectPartnerMasterTotalCount(partnerMaster);
			partnerMaster.setTotListSize(records);
			list = partnerMapper.selectPartnerList(partnerMaster);
		}
		
		map.put("page", partnerMaster.getCurPage());
		map.put("total", partnerMaster.getTotBlockSize());
		map.put("records", records);
		map.put("rows", list);
		
		return map; 
	}
	
	@Override
	public Map<String, Object> getIdentificationProject(Project project) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		List<Project> list = null;

		project.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_CONFIRM);
		int records = projectMapper.selectProjectTotalCount(project);
		project.setTotListSize(records);
		
		String ossId = project.getOssId();

		if (!StringUtil.isEmpty(ossId)) {
			list = projectMapper.selectUnlimitedOssComponentBomList(project);
		} else {
			list = projectMapper.selectProjectList(project);
		}
		
		if (list != null) {
			for (Project bean : list) {
				// distribution type code 변환
				if (!isEmpty(bean.getDistributionType())) {
					bean.setDistributionType(CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTION_TYPE, bean.getDistributionType()));
				}
			}
		}

		map.put("page", project.getCurPage());
		map.put("total", project.getTotBlockSize());
		map.put("records", records);
		map.put("rows", list);
	
		return map;
	}

	@Override
	@Transactional
	public void registComponentsBat(String prjId, String identificationSubStatusBat, List<ProjectIdentification> ossComponents,
			List<List<ProjectIdentification>> ossComponentsLicense, boolean prjYn) {
		// 컴포넌트 마스터 라이센스 지우기
		ProjectIdentification deleteparam = new ProjectIdentification();
		deleteparam.setReferenceId(prjId);
		deleteparam.setReferenceDiv(prjYn?CoConstDef.CD_DTL_COMPONENT_ID_BAT:CoConstDef.CD_DTL_COMPONENT_PARTNER_BAT); // 3rd 추가
		List<OssComponents> componentsId = projectMapper.selectComponentId(deleteparam);
		
		for (int j = 0; j < componentsId.size(); j++){
			projectMapper.deleteOssComponentsLicense(componentsId.get(j));
		}
		
		// // 한건도 없을시 프로젝트 마스터 BAT 사용가능여부가 N이면 N 그외 null
		if (ossComponents.size()==0 && prjYn){
			Project projectSubStatus = new Project();
			projectSubStatus.setPrjId(prjId);
			
			if (!StringUtil.isEmpty(identificationSubStatusBat)){
				projectSubStatus.setIdentificationSubStatusBat(identificationSubStatusBat);
			}else{
				projectSubStatus.setIdentificationSubStatusBat("X");
			}			
			
			projectSubStatus.setModifier(projectSubStatus.getLoginUserName());
			projectSubStatus.setModifiedDate(projectSubStatus.getCreatedDate());
			
			projectMapper.updateProjectMaster(projectSubStatus);
		}
		
		//deleteRows
		List<String> deleteRows = new ArrayList<String>();

		Project prjParam = new Project();
		prjParam.setReferenceDiv(prjYn?"12":"20");
		prjParam.setReferenceId(prjId);
		int ossComponentIdx = projectMapper.selectOssComponentMaxIdx(prjParam);
		
		// 컴포넌트 등록
		for (int i = 0; i < ossComponents.size(); i++) {
			ProjectIdentification ossBean = ossComponents.get(i);
			
			// oss_id를 다시 찾는다. (oss name과 oss id가 일치하지 않는 경우가 있을 수 있음)
			ossBean = CommonFunction.findOssIdAndName(ossBean);
			if (isEmpty(ossBean.getOssId())) {
				ossBean.setOssId(null);
			}
			
			// BAT STATUS 등록
			if (i==0 && prjYn){
				Project projectStatus = projectMapper.selectProjectMaster(prjId);
				
				// 최초 상태이면 PROG
				if (StringUtil.isEmpty(projectStatus.getIdentificationStatus())) {
					projectStatus.setIdentificationStatus("PROG");
				}
				
				// 프로젝트 마스터 BAT 사용가능여부가 N 이면 N 그외 Y
				if (!StringUtil.isEmpty(identificationSubStatusBat)) {
					projectStatus.setIdentificationSubStatusBat(identificationSubStatusBat);
				} else {
					projectStatus.setIdentificationSubStatusBat(CoConstDef.FLAG_YES);
				}
				
				projectStatus.setModifier(projectStatus.getLoginUserName());
				projectStatus.setModifiedDate(projectStatus.getCreatedDate());
				
				projectMapper.updateProjectMaster(projectStatus);
			}
			
			//update
			if (!StringUtil.contains(ossBean.getGridId(), CoConstDef.GRID_NEWROW_DEFAULT_PREFIX)){
				//ossComponents 등록
				projectMapper.updateSrcOssList(ossBean);
				deleteRows.add(ossBean.getComponentId());
				
				//멀티라이센스일 경우
				if ("M".equals(ossBean.getLicenseDiv())){
					for (List<ProjectIdentification> comLicenseList : ossComponentsLicense) {
						for (ProjectIdentification comLicense : comLicenseList) {
							if (ossBean.getComponentId().equals(comLicense.getComponentId())){
								OssComponentsLicense license = new OssComponentsLicense();
								// 컴포넌트 ID 설정
								license.setComponentId(comLicense.getComponentId());
								
								// 라이센스 ID 설정
								if (StringUtil.isEmpty(comLicense.getLicenseId())) {
									license.setLicenseId(CommonFunction.getLicenseIdByName(comLicense.getLicenseName()));
								} else {
									license.setLicenseId(comLicense.getLicenseId());
								}
								
								// 기타 설정
								license.setLicenseName(comLicense.getLicenseName());
								license.setLicenseText(comLicense.getLicenseText());
								license.setCopyrightText(comLicense.getCopyrightText());
								license.setExcludeYn(avoidNull(comLicense.getExcludeYn(), CoConstDef.FLAG_NO));
								
								// 라이센스 등록
								projectMapper.registComponentLicense(license);
							}
						}
					}
				} else{ // 싱글라이센스일경우
					OssComponentsLicense license = new OssComponentsLicense();
					// 컴포넌트 ID 설정
					license.setComponentId(ossBean.getComponentId());
					
					// 라이센스 ID 설정
					if (StringUtil.isEmpty(ossBean.getLicenseId())) {
						license.setLicenseId(CommonFunction.getLicenseIdByName(ossBean.getLicenseName()));
					} else {
						license.setLicenseId(ossBean.getLicenseId());
					}
					
					// 기타 설정
					license.setLicenseName(ossBean.getLicenseName());
					license.setLicenseText(ossBean.getLicenseText());
					license.setCopyrightText(ossBean.getCopyrightText());
					license.setExcludeYn(CoConstDef.FLAG_NO);
					
					// 라이센스 등록
					projectMapper.registComponentLicense(license);
				}
			} else { //insert
				//ossComponents 등록
				String exComponentId = ossBean.getGridId();
				ossBean.setReferenceId(prjId);
				ossBean.setReferenceDiv(prjYn?"12":"20"); // 3rd 추가
				ossBean.setComponentIdx(Integer.toString(ossComponentIdx++));
				projectMapper.insertSrcOssList(ossBean);
				deleteRows.add(ossBean.getComponentId());
				
				//멀티라이센스일 경우
				if ("M".equals(ossBean.getLicenseDiv())){
					for (List<ProjectIdentification> comLicenseList : ossComponentsLicense) {
						for (ProjectIdentification comLicense : comLicenseList) {
							if (exComponentId.equals(comLicense.getComponentId())){
								OssComponentsLicense license = new OssComponentsLicense();
								// 컴포넌트 ID 설정
								license.setComponentId(projectMapper.selectLastComponent());
								
								// 라이센스 ID 설정
								if (StringUtil.isEmpty(comLicense.getLicenseId())) {
									license.setLicenseId(CommonFunction.getLicenseIdByName(comLicense.getLicenseName()));
								} else {
									license.setLicenseId(comLicense.getLicenseId());
								}
								
								// 기타 설정
								license.setLicenseName(comLicense.getLicenseName());
								license.setLicenseText(comLicense.getLicenseText());
								license.setCopyrightText(comLicense.getCopyrightText());
								license.setExcludeYn(avoidNull(comLicense.getExcludeYn(), CoConstDef.FLAG_NO));
								
								// 라이센스 등록
								projectMapper.registComponentLicense(license);
							}
						}
					}
				} else { //싱글라이센스일경우
					OssComponentsLicense license = new OssComponentsLicense();
					// 컴포넌트 ID 설정
					license.setComponentId(projectMapper.selectLastComponent());
					
					// 라이센스 ID 설정
					if (StringUtil.isEmpty(ossBean.getLicenseId())) {
						license.setLicenseId(CommonFunction.getLicenseIdByName(ossBean.getLicenseName()));
					} else {
						license.setLicenseId(ossBean.getLicenseId());
					}
					
					// 기타 설정
					license.setLicenseName(ossBean.getLicenseName());
					license.setLicenseText(ossBean.getLicenseText());
					license.setCopyrightText(ossBean.getCopyrightText());
					license.setExcludeYn(CoConstDef.FLAG_NO);
					
					// 라이센스 등록
					projectMapper.registComponentLicense(license);
				}
			}
		}
		
		//delete
		OssComponents param = new OssComponents();
		param.setReferenceDiv(prjYn ? CoConstDef.CD_DTL_COMPONENT_ID_BAT : CoConstDef.CD_DTL_COMPONENT_PARTNER);
		param.setReferenceId(prjId);
		param.setOssComponentsIdList(deleteRows);
		
		projectMapper.deleteOssComponentsWithIds(param);
	}

	@Override
	public Map<String, Object> getPartnerOssList(OssComponents ossComponents) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		String referenceId = ossComponents.getReferenceId();
		
		ossComponents.setReferenceDiv(avoidNull(ossComponents.getReferenceDiv(), CoConstDef.CD_DTL_COMPONENT_PARTNER));
		List<OssComponents> list = projectMapper.getPartnerOssList(ossComponents);
		ProjectIdentification param = new ProjectIdentification();
		
		for (OssComponents oc : list){
			if (!isEmpty(referenceId) && isEmpty(oc.getRefPartnerId())) {
				oc.setRefPartnerId(referenceId);
			}
			if (CoConstDef.FLAG_YES.equals(oc.getExcludeYn())) {
				param.addComponentIdList(oc.getComponentId());
			}
		}
		
		Map<String, List<ProjectIdentification>> licenseMap = new HashMap<>();
		if (param.getComponentIdList() != null && !param.getComponentIdList().isEmpty()) {
			List<ProjectIdentification> subGridData = projectMapper.identificationSubGrid(param);
			for (ProjectIdentification ocl : subGridData) {
				String key = ocl.getComponentId();
				List<ProjectIdentification> thridLicenses = null;
				if (licenseMap.containsKey(key)) {
					thridLicenses = licenseMap.get(ocl.getComponentId());
				} else {
					thridLicenses = new ArrayList<>();
				}
				ocl.setEditable(CoConstDef.FLAG_YES);
				thridLicenses.add(ocl);
				licenseMap.put(key, thridLicenses);
			}
			
			for (OssComponents oc : list){
				if (licenseMap.containsKey(oc.getComponentId())) {
					List<ProjectIdentification> licenseList = licenseMap.get(oc.getComponentId());
					oc.setLicenseName(licenseList.get(0).getLicenseName());
					oc.setLicenseText(licenseList.get(0).getLicenseText());
					oc.setCopyrightText(licenseList.get(0).getCopyrightText());
				}
			}
		}
		
		map.put("rows", list);
		
		return map; 
	}
	
	@Override
	public List<ProjectIdentification> getBomListExcel(ProjectIdentification bom) {
		bom.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);
		List<ProjectIdentification> list = projectMapper.selectBomList(bom);
		Comparator<ProjectIdentification> compare = Comparator
				.comparing(ProjectIdentification::getLicenseTypeIdx)
				.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(ProjectIdentification::getOssVersion, (str1, str2) -> str2.compareTo(str1))
				.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
				.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder())
				.thenComparing(ProjectIdentification::getMergeOrder);
		list.sort(compare);
		
		Map<String, List<OssComponentsLicense>> bomLicenseMap = new HashMap<>();
		List<OssComponentsLicense> bomLicenseList = projectMapper.selectBomLicenseList(bom);
		for (OssComponentsLicense ocl : bomLicenseList) {
			String key = ocl.getComponentId();
			List<OssComponentsLicense> bomLicenses = null;
			if (bomLicenseMap.containsKey(key)) {
				bomLicenses = bomLicenseMap.get(ocl.getComponentId());
			} else {
				bomLicenses = new ArrayList<>();
			}
			bomLicenses.add(ocl);
			bomLicenseMap.put(key, bomLicenses);
		}
		
		List<ProjectIdentification> result = new ArrayList<>();
		
		List<OssComponentsLicense> license = null;
		String licenseId = "";
		String licenseName = "";
		String licenseText = "";
		String copyrightText = "";
		
		// 대상 컴포넌트 추출
		for (int i = 0; i < list.size(); i++) {
			if (list.get(i).getComponentId() != null) {
				// 컴포넌트 라이센스 조회
				list.get(i).setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);
				if (bomLicenseMap.containsKey(list.get(i).getComponentId())) {
					license = bomLicenseMap.get(list.get(i).getComponentId());
					
					for (int j = 0; j < license.size(); j++){
						if (j == 0) {
							licenseId = license.get(j).getLicenseId();
							licenseName = license.get(j).getLicenseName();
							licenseText = license.get(j).getLicenseText();
							copyrightText = license.get(j).getCopyrightText();
						} else {
							licenseId = licenseId + ","+license.get(j).getLicenseId();
							licenseName = licenseName + ","+license.get(j).getLicenseName();
							licenseText = licenseText + ","+license.get(j).getLicenseText();
							copyrightText = copyrightText + ","+license.get(j).getCopyrightText();
						}
					}
					list.get(i).setLicenseId(licenseId);
					list.get(i).setLicenseName(licenseName);
					list.get(i).setLicenseText(licenseText);
					list.get(i).setCopyrightText(copyrightText);
				}
				
//				license = projectMapper.selectBomLicense(list.get(i));
//				for (int j = 0; j < license.size(); j++){
//					if (j == 0) {
//						licenseId = license.get(j).getLicenseId();
//						licenseName = license.get(j).getLicenseName();
//						licenseText = license.get(j).getLicenseText();
//						copyrightText = license.get(j).getCopyrightText();
//					} else {
//						licenseId = licenseId + ","+license.get(j).getLicenseId();
//						licenseName = licenseName + ","+license.get(j).getLicenseName();
//						licenseText = licenseText + ","+license.get(j).getLicenseText();
//						copyrightText = copyrightText + ","+license.get(j).getCopyrightText();
//					}
//				}
//				
//				list.get(i).setLicenseId(licenseId);
//				list.get(i).setLicenseName(licenseName);
//				list.get(i).setLicenseText(licenseText);
//				list.get(i).setCopyrightText(copyrightText);
				
				// oss Name은 작성하고, oss Version은 작성하지 않은 case경우 해당 분기문에서 처리
				if (isEmpty(list.get(i).getCveId()) 
						&& isEmpty(list.get(i).getOssVersion()) 
						&& !isEmpty(list.get(i).getCvssScoreMax())
						&& !("-".equals(list.get(i).getOssName()))) { 
					String[] cvssScoreMax = list.get(i).getCvssScoreMax().split("\\@");
					list.get(i).setCvssScore(cvssScoreMax[0]);
					list.get(i).setCveId(cvssScoreMax[1]);
				}
				
				result.add(list.get(i));
			}
		}
		
		return result;
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> getIdentificationProjectSearch(ProjectIdentification projectIdentification) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		boolean isExcluded = false;
		
		Project project = getProjectBasicInfo(projectIdentification.getReferenceId());
		if (!CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(avoidNull(projectIdentification.getReferenceDiv()))) {
			project.setSrcAndroidNoticeFileId(projectIdentification.getAndroidNoticeFileId());
			project.setSrcAndroidResultFileId(projectIdentification.getAndroidResultFileId());
			project.setAndroidNoticeFile(projectMapper.selectAndroidNoticeFile(project));
			project.setAndroidResultFile(projectMapper.selectAndroidResultFile(project));
		}
		
		List<ProjectIdentification> list = projectMapper.getIdentificationProjectSearch(projectIdentification);
		if (CollectionUtils.isNotEmpty(list)) {
			List<ProjectIdentification> customList = list.stream().filter(e -> !CoConstDef.FLAG_YES.equals(avoidNull(e.getExcludeYn()))).collect(Collectors.toList());
			if (list.size() != customList.size()) {
				isExcluded = true;
				list = customList;
			}
		}
		
		int thirdCount = list.stream().filter(e -> CoConstDef.CD_DTL_COMPONENT_ID_PARTNER.equals(e.getReferenceDiv())).collect(Collectors.toList()).size();
		if (thirdCount > 0) {
			OssComponents ossComponent = new OssComponents();
			ossComponent.setPrjId(projectIdentification.getReferenceId());
			Map<String, Object> partnerInfoMap = getProjectToAddList(ossComponent);
			
			if (partnerInfoMap.containsKey("rows")) {
				List<PartnerMaster> partnerList = (List<PartnerMaster>) partnerInfoMap.get("rows");
				map.put("thirdInfo", partnerList);
				
				List<OssComponents> addPartnerOssList = new ArrayList<>();
				OssComponents component = new OssComponents();
				for (PartnerMaster partner : partnerList) {
					component.setReferenceId(partner.getPartnerId());
					component.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM);
					
					// select partner Data
					Map<String, Object> resultMap = getPartnerOssList(component);
					List<OssComponents> partnerOssList = (List<OssComponents>) resultMap.get("rows");
					if (CollectionUtils.isNotEmpty(partnerOssList)) {
						addPartnerOssList.addAll(partnerOssList);
					}
				}
				
				map.put("thirdData", addPartnerOssList);
			}
		}
		
		map.put("isExcluded", isExcluded);
		map.put("rows", list);
		map.put("project", project);
		
		return map; 
	}

	@Override
	public Map<String, Object> getIdentificationThird(OssComponents ossComponents) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		
		ossComponents.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
		List<ProjectIdentification> list = projectMapper.getPartnerOssListValidation(ossComponents);
		List<String> componentIdList = new ArrayList<>();
		Map<String, ProjectIdentification> componentIdLicenseMap = new HashMap<>();
		
		for (ProjectIdentification oc : list) {
			if (CoConstDef.FLAG_YES.equals(oc.getExcludeYn())) {
				componentIdList.add(oc.getComponentId());
			}
		}
		
		if (!componentIdList.isEmpty()) {
			ProjectIdentification pi = new ProjectIdentification();
			pi.setComponentIdList(componentIdList);
			List<ProjectIdentification> subGridData = projectMapper.identificationSubGrid(pi);
			subGridData.forEach(projectIdentification -> {
				String key = projectIdentification.getComponentId();
				if (!componentIdLicenseMap.containsKey(key)) {
					componentIdLicenseMap.put(key, projectIdentification);
				}
			});
			
			for (ProjectIdentification oc : list) {
				if (componentIdLicenseMap.containsKey(oc.getComponentId())) {
					ProjectIdentification PI = componentIdLicenseMap.get(oc.getComponentId());
					oc.setLicenseName(PI.getLicenseName());
					oc.setLicenseText(PI.getLicenseText());
					oc.setCopyrightText(PI.getCopyrightText());
				}
			}
		}
		
		T2CoProjectValidator pv = new T2CoProjectValidator();
		
		if (list != null) {
			pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_PARTNER);

			// main grid
			pv.setAppendix("mainList", list);

			T2CoValidationResult vr = pv.validate(new HashMap<>());
			// return validator result
			// Identification, 3rd Party 의 OSS Table 정렬 순위 변경 - Restriction 추가
			map.put("rows", CommonFunction.identificationSortByValidInfo(list, vr.getValidMessageMap(), vr.getDiffMessageMap(), vr.getInfoMessageMap(), false, true));
			
			if (!vr.isValid()) {
				map.put("validData", vr.getValidMessageMap());
			}
			
			if (!vr.isDiff()) {
				map.put("diffData", vr.getDiffMessageMap());
			}
			
			if (vr.hasInfo()) {
				map.put("infoData", vr.getInfoMessageMap());
			}
		}
		
		return map; 
	}

	@Override
	@Cacheable(value="autocompleteProjectCache", key="{#root.methodName, #project?.creator}")
	public List<Project> getProjectVersionList(Project project) {
		return projectMapper.getProjectVersionList(project);
	}
	
	@Override
	public List<Project> getProjectDivisionList(Project project) {
		return projectMapper.getProjectDivisionList(project);
	}
	
	@Override
	public Map<String, Object> applySrcAndroidModel(List<ProjectIdentification> reportData, List<String> noticeBinaryList) throws IOException {
		Map<String, Object> resultMap = new HashMap<>();
		Map<String, String> validMap = new HashMap<>();

		if (noticeBinaryList != null) {
			for (ProjectIdentification bean : reportData) {
				String binaryNm = bean.getBinaryName();
				String binaryNameWithoutPath = binaryNm;

				if (binaryNm.indexOf("/") > -1) {
					if (!binaryNm.endsWith("/")) {
						binaryNameWithoutPath = binaryNm.substring(binaryNm.lastIndexOf("/") + 1);
					}
				}
				bean.setBinaryNotice("nok");
				if (noticeBinaryList.contains(binaryNameWithoutPath)) {
					bean.setBinaryNotice("ok");
				} else {
					try {
						ArrayList<String> apex_name_to_search = new ArrayList<String>();
						Pattern pattern = Pattern.compile("apex/([^/]+)/");
						Matcher matcher = pattern.matcher(binaryNm);
						while (matcher.find()) {
							String apex_name = matcher.group(1);
							if (!apex_name.isEmpty()) {
								apex_name_to_search.add(apex_name + ".apex");
								apex_name_to_search.add(apex_name + ".capex");
								apex_name_to_search.add(apex_name + "_compressed.apex");
								apex_name_to_search.add(apex_name + "-uncompressed.apex");
							}
							break;
						}
						for (String apex_search : apex_name_to_search) {
							if (noticeBinaryList.contains(apex_search)) {
								bean.setBinaryNotice("ok");
								break;
							}
						}
					} catch (Exception e) {
						log.debug(e.getMessage());
					}
				}
			}
		} else {
			for (ProjectIdentification bean : reportData) {
				bean.setBinaryNotice("nok");
			}
		}
		
		resultMap.put("reportData", reportData);
		
		if (!validMap.isEmpty()) {
			resultMap.put("validData", validMap);
		}
		
		return resultMap;
	}

	@Override
	public List<UploadFile> selectAndroidFileDetail(Project project) {
		List<T2File> file = projectMapper.selectAndroidCsvFile(project);
		UploadFile param = new UploadFile();
		param.setFileName(file.get(0).getLogiNm());
		
		List<UploadFile> result = new ArrayList<UploadFile>();
		result.add(param);
		
		return result;
	}

	@Override
	public Map<String, Object> getOssIdCheck(ProjectIdentification projectIdentification) {
		ProjectIdentification ossIdInfo = projectMapper.getOssId(projectIdentification);
		
		HashMap<String, Object> map = new HashMap<String, Object>();
		map.put("ossIdInfo", ossIdInfo);
		
		return map;
	}

	@Override
	public String checkChangedIdentification(String prjId, List<ProjectIdentification> androidData, List<List<ProjectIdentification>> androidSubData, String applicableAndroid){
		List<String> dbInfoList = projectMapper.checkChangedIdentification(prjId);

		Project prjDetail = new Project();
		prjDetail.setPrjId(prjId);
		prjDetail = getProjectDetail(prjDetail);
		String noticeTypeEtc = prjDetail.getNoticeTypeEtc();
		String noticeTypeEtcStr = "Bin(" + CoCodeManager.getCodeString(CoConstDef.CD_PLATFORM_GENERATED, noticeTypeEtc) + ")";

		Project projectInfo = projectMapper.selectProjectMaster2(prjId);
		List<String> dbAndroidList = new ArrayList<>();
		List<String> androidList = null;
		List<String> androidList2 = null;

		boolean androidUseFlag = CoConstDef.FLAG_NO.equals(applicableAndroid);
		boolean dbAndroidUseFlag = CoConstDef.FLAG_NO.equals(projectInfo.getIdentificationSubStatusAndroid());

		if (androidUseFlag != dbAndroidUseFlag) {
			return getMessage("msg.project.check.changed", new String[]{noticeTypeEtcStr});
		}

		if (dbInfoList != null && !dbInfoList.isEmpty()) {
			for (String key : dbInfoList) {
				key = key.toUpperCase();
				if (!dbAndroidUseFlag && key.startsWith(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID)) {
					dbAndroidList.add(key);
				}
			}
		}
		if (!androidUseFlag && androidData != null && androidSubData != null) {
			androidList = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID, androidData, androidSubData);
			androidList2 = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID, androidData, androidSubData, true);
		}

		if (androidList == null) {
			androidList = new ArrayList<>();
			androidList2 = new ArrayList<>();
		}

		List<String> diffList = new ArrayList<>();
		if (androidList.size() != dbAndroidList.size() || !compareList(androidList, androidList2, dbAndroidList)) {
			diffList.add(noticeTypeEtcStr);
		}
		if (!diffList.isEmpty()) {
			return getMessage("msg.project.check.changed", new String[]{StringUtil.join(diffList, ", ")});
		}
		return null;
	}

	@Override
	public String checkChangedIdentification(String prjId, List<ProjectIdentification> partyData, List<ProjectIdentification> srcData, List<List<ProjectIdentification>> srcSubData,
			List<ProjectIdentification> binData, List<List<ProjectIdentification>> binSubData, List<ProjectIdentification> depData, List<List<ProjectIdentification>> depSubData, Map<String, Object> param) {
		
		// 현재 DB에 등록되어 있는 정보와 CLIENT에서 넘어온 정보를 SORT 한 후 문자열로 비교한다.
		// TRIM, 대소문자를 무시하고, 주요 칼럼만 비교한다.
		List<String> dbInfoList = projectMapper.checkChangedIdentification(prjId);
		
		Project projectInfo = projectMapper.selectProjectMaster2(prjId);
		
		List<String> dbPartnerList = new ArrayList<>();
		List<String> dbSrcList = new ArrayList<>();
		List<String> dbBinList = new ArrayList<>();
		List<String> dbDepList = new ArrayList<>();

		List<String> partnerList = null;
		List<String> srcList = null;
		List<String> binList = null;
		List<String> depList = null;

		// LICENSE NAME으로 비교시 SHORT IDENTIFIER로 설정된 경우 에러로 판단하는 오류 대응을 위해 두가지 패턴으로 체크
		List<String> partnerList2 = null;
		List<String> srcList2 = null;
		List<String> binList2 = null;
		List<String> depList2 = null;

		String applicableParty = (String) param.getOrDefault("applicableParty", CoConstDef.FLAG_YES);
		String applicableSrc = (String) param.getOrDefault("applicableSrc", CoConstDef.FLAG_YES);
		String applicableBin = (String) param.getOrDefault("applicableBin", CoConstDef.FLAG_YES);
		String applicableDep = (String) param.getOrDefault("applicableDep", CoConstDef.FLAG_YES);
		
		boolean partnerUseFlag = CoConstDef.FLAG_NO.equals(applicableParty);
		boolean srcUseFlag = CoConstDef.FLAG_NO.equals(applicableSrc);
		boolean binUseFlag = CoConstDef.FLAG_NO.equals(applicableBin);
		boolean depUseFlag = CoConstDef.FLAG_NO.equals(applicableDep);
		
		boolean dbPartnerUseFlag = CoConstDef.FLAG_NO.equals(projectInfo.getIdentificationSubStatusPartner());
		boolean dbSrcUseFlag = CoConstDef.FLAG_NO.equals(projectInfo.getIdentificationSubStatusSrc());
		boolean dbBinUseFlag = CoConstDef.FLAG_NO.equals(projectInfo.getIdentificationSubStatusBin());
		boolean dbDepUseFlag = CoConstDef.FLAG_NO.equals(projectInfo.getIdentificationSubStatusDep());

		if (CollectionUtils.isNotEmpty(dbInfoList)) {
 			for (String key : dbInfoList) {
 				key = key.toUpperCase();
 				if (!dbPartnerUseFlag && key.startsWith(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER)) {
 					// 3rd의 경우 라이선스를 무시하고 key를 생성하기 때문에 중복되는 경우가 있음
 					if (!dbPartnerList.contains(key)) {
 						dbPartnerList.add(key);
 					}
 				} else if (!dbSrcUseFlag && key.startsWith(CoConstDef.CD_DTL_COMPONENT_ID_SRC)) {
 					dbSrcList.add(key);
 				} else if (!dbBinUseFlag && key.startsWith(CoConstDef.CD_DTL_COMPONENT_ID_BIN)) {
 					dbBinList.add(key);
 				} else if (!dbDepUseFlag && key.startsWith(CoConstDef.CD_DTL_COMPONENT_ID_DEP)) {
					dbDepList.add(key);
				}
 			}
		}
		
		List<String> diffList = new ArrayList<>();
		if (CollectionUtils.isNotEmpty(partyData)) {
			if (partnerUseFlag != dbPartnerUseFlag) {
				return getMessage("msg.project.check.changed", new String[]{CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER)});
			}
			if (!partnerUseFlag) {
	 			partnerList = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, partyData, null);
	 			partnerList2 = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, partyData, null, true);
	 		}
			if (CollectionUtils.isEmpty(partnerList)) {
	 			partnerList = new ArrayList<>();
	 			partnerList2 = new ArrayList<>();
	 		}
			if (partnerList.size() != dbPartnerList.size() || !compareList(partnerList, partnerList2, dbPartnerList)) {
				diffList.add(CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER));
			}
		} else if (CollectionUtils.isNotEmpty(srcData)) {
			if (srcUseFlag != dbSrcUseFlag) {
				return getMessage("msg.project.check.changed", new String[]{CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_SRC)});
			}
			if (!srcUseFlag) {
	 			srcList = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_SRC, srcData, srcSubData);
	 			srcList2 = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_SRC, srcData, srcSubData, true);
	 		}
			if (CollectionUtils.isEmpty(srcList)) {
	 			srcList = new ArrayList<>();
	 			srcList2 = new ArrayList<>();
	 		}
			if (srcList.size() != dbSrcList.size() || !compareList(srcList, srcList2, dbSrcList)) {
				diffList.add(CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_SRC));
			}
		} else if (CollectionUtils.isNotEmpty(binData)) {
			if (binUseFlag != dbBinUseFlag) {
				return getMessage("msg.project.check.changed", new String[]{CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_BIN)});
			}
			if (!binUseFlag) {
	 			binList = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_BIN, binData, binSubData);
	 			binList2 = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_BIN, binData, binSubData, true);
	 		}
			if (CollectionUtils.isEmpty(binList)) {
	 			binList = new ArrayList<>();
	 			binList2 = new ArrayList<>();
	 		}
			if (binList.size() != dbBinList.size() || !compareList(binList, binList2, dbBinList)) {
				diffList.add(CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_BIN));
			}
		} else if (CollectionUtils.isNotEmpty(depData)) { 
			if (depUseFlag != dbDepUseFlag) {
				return getMessage("msg.project.check.changed", new String[]{CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_DEP)});
			}
			if (!depUseFlag) {
				depList = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_DEP, depData, depSubData);
				depList2 = makeCompareKey(CoConstDef.CD_DTL_COMPONENT_ID_DEP, depData, depSubData, true);
			}
			if (CollectionUtils.isEmpty(depList)) {
				depList = new ArrayList<>();
				depList2 = new ArrayList<>();
			}
			if (depList.size() != dbDepList.size() || !compareList(depList, depList2, dbDepList)) {
				diffList.add(CoCodeManager.getCodeString(CoConstDef.CD_COMPONENT_DIVISION, CoConstDef.CD_DTL_COMPONENT_ID_DEP));
			}
		}

 		// 1) 건수 비교 
 		// 2) 건수가 동일하기 때문에 sort후 text 비교
		if (CollectionUtils.isNotEmpty(diffList)) {
			return getMessage("msg.project.check.changed", new String[]{StringUtil.join(diffList, ", ")});
		}
		return null;
	}
	
	private boolean compareList(List<String> list, List<String> list2, List<String> dbList) {
		if (list.size() != dbList.size()) {
			return false;
		}
		
		Collections.sort(list);
		Collections.sort(list2);
		Collections.sort(dbList);
		
		for (int i=0; i<list.size(); i++) {
			if (!list.get(i).equalsIgnoreCase(dbList.get(i)) && !list2.get(i).equalsIgnoreCase(dbList.get(i))) {
				return false;
			}
		}
		
		return true;
	}
	
	private List<String> makeCompareKey(String type, List<ProjectIdentification> data, List<List<ProjectIdentification>> subData) {
		return makeCompareKey(type, data, subData, false);
	}
	
	private List<String> makeCompareKey(String type, List<ProjectIdentification> data, List<List<ProjectIdentification>> subData, boolean convertShortLicenseName) {
		List<String> list = new ArrayList<>();
		
		if (data != null) {
			Set<String> chkSet = new HashSet<>();
			for (ProjectIdentification bean : data) {
				String componentId = bean.getComponentId();
			    String ossName = avoidNull(bean.getOssName()).trim();
			    String ossVersion = avoidNull(bean.getOssVersion()).trim();
			    String beanExcludeYn = avoidNull(bean.getExcludeYn(), CoConstDef.FLAG_NO);

			    if (CoConstDef.CD_DTL_COMPONENT_ID_PARTNER.equals(type)) {
			    	String key = String.join("|", type, ossName, ossVersion, avoidNull(bean.getRefPartnerId()).trim(), beanExcludeYn).toUpperCase();
			    	if (chkSet.add(key)) {
			    		list.add(key);
			    	}
			    } else if (subData != null) {
			        if (bean.getComponentLicenseList() != null) {
			            for (ProjectIdentification license : bean.getComponentLicenseList()) {
			                String licenseName = avoidNull(convertLicenseShortName(license.getLicenseName(), convertShortLicenseName)).trim();
			                String _key = (componentId + "|" + licenseName).toUpperCase();
			                if (chkSet.add(_key)) {
			                	String key = String.join("|", type, ossName, ossVersion, licenseName, beanExcludeYn, avoidNull(license.getExcludeYn(), CoConstDef.FLAG_NO)).toUpperCase();
			                	list.add(key);
			                }
			            }
			        } else {
			        	String key = String.join("|", type, ossName, ossVersion, "", beanExcludeYn, beanExcludeYn).toUpperCase();
			        	list.add(key);
			        }
			    }
			}
			chkSet.clear();
		}
		
		return list;
	}
	
	/**
	 * 라이선스 명칭을 기준으로 short identifier인 경우 정식명칭을, 정식명칭(또는 닉네임)이면서, short identifier가 설정되어 있는 경우는 short identifier를 반환한다.
	 * 그외 경우는 그대로 반환
	 * @param licenseName
	 * @param convertShortLicenseName
	 * @return
	 */
	private String convertLicenseShortName(String licenseName, boolean convertShortLicenseName) {
		if (convertShortLicenseName && !isEmpty(licenseName)) {
			if (CoCodeManager.LICENSE_INFO_UPPER.containsKey(licenseName.toUpperCase())) {
				LicenseMaster master = CoCodeManager.LICENSE_INFO_UPPER.get(licenseName.toUpperCase());
				
				if (master != null) {
					// 현재 라이선스 명이 short identifier 이면 정식 명칭을 반환
					if (licenseName.equals(master.getShortIdentifier())) {
						licenseName = master.getLicenseNameTemp();
					} else if (!isEmpty(master.getShortIdentifier())) {
						// 현재 라이선스 명이 정식 명칭 (또는 닉네임) 인 경우 short identifier를 반환
						licenseName = master.getShortIdentifier();
					}
				}
			}
		}
		
		return avoidNull(licenseName).trim();
	}
	
//	private List<ProjectIdentification> findLicense(String gridId, List<List<ProjectIdentification>> componentLicenseList) {
//		List<ProjectIdentification> licenseList = new ArrayList<>();
//		if (componentLicenseList != null && !componentLicenseList.isEmpty()) {
//			boolean breakFlag = false;
//			for (List<ProjectIdentification> list : componentLicenseList) {
//				for (ProjectIdentification bean : list) {
//					String key = gridId;
//					if (bean.getGridId().startsWith(key)) {
//						licenseList.add(bean);
//						breakFlag = true;
//					}
//				}
//				if (breakFlag) {
//					break;
//				}
//			}
//		}
//		return licenseList;
//	}
	
	@Override
	public Map<String, Map<String, String>> getProjectDownloadExpandInfo(Project param) {
		Map<String, Map<String, String>> resultMap = new HashMap<>();
		
		if (param.getPrjIdList() != null && !param.getPrjIdList().isEmpty()) {
			List<Map<String, String>> list = projectMapper.getProjectDownloadExpandInfo(param);
			
			if (list != null) {
				for (Map<String, String> map : list) {
					resultMap.put(String.valueOf(map.get("PRJ_ID")), map);
				}
			}
		}
		
		return resultMap;
	}

	@Override
	public void cancelFileDel(Project project) {
		if (project.getCsvFile() != null) {
			for (int i = 0; i < project.getCsvFile().size(); i++) {
				projectMapper.deleteFileBySeq(project.getCsvFile().get(i));
			}				
		}
	}

	@Override
	public List<OssComponents> selectOssComponentsListByComponentIds(OssComponents param) {
		return projectMapper.selectOssComponentsListByComponentIds(param);
	}

	@Override
	public Map<String, Object> getFileInfo(ProjectIdentification identification) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		
		Project project = new Project();
		project.setSrcAndroidCsvFileId(identification.getAndroidCsvFileId());
		project.setSrcAndroidNoticeFileId(identification.getAndroidNoticeFileId());
		project.setSrcAndroidResultFileId(identification.getAndroidResultFileId());
		
		project.setAndroidCsvFile(projectMapper.selectAndroidCsvFile(project));
		project.setAndroidNoticeFile(projectMapper.selectAndroidNoticeFile(project));
		project.setAndroidResultFile(projectMapper.selectAndroidResultFile(project));
		
		map.put("project", project);
		
		return map; 
	}

	@Override
	public Map<String, Object> get3rdMapList(Project project, boolean isCommon) {
		List<PartnerMaster> list = new ArrayList<PartnerMaster>();
		list = partnerMapper.select3rdMapList(project);
		if (CollectionUtils.isNotEmpty(list)) {
			List<PartnerMaster> customList = new ArrayList<>();
			for (PartnerMaster bean : list) {
				int existCnt = projectMapper.checkAddProject(project.getPrjId(), bean.getPartnerId(), CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
				if (isCommon) {
					if (existCnt > 0) {
						customList.add(bean);
					}
				} else {
					if (existCnt == 0) {
						customList.add(bean);
					}
				}
			}
			list = customList;
		}
		HashMap<String, Object> map = new HashMap<String, Object>();
		map.put("rows", list);
		
		return map; 
	}

	private Map<String, Object> getThirdPartyMap(String prjId) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		
		List<PartnerMaster> list = partnerMapper.selectThirdPartyMapList(prjId);
		
		map.put("rows", list);
		return map; 
	}

	@Override
	public List<Project> getWatcherList(Project project) {
		List<Project> watcherList = projectMapper.selectWatchersList(project);
		
		return watcherList;
	}

	/**
	 * oss Nickname convert
	 * @param ossComponentList
	 * @return
	 */
	@Override
	public List<ProjectIdentification> convertOssNickName(List<ProjectIdentification> ossComponentList) {
		List<String> ossCheckParam = new ArrayList<>();
		List<OssMaster> ossNickNameList = null;
		Map<String, OssMaster> ossNickNameConvertMap = new HashMap<>();
		
		for (ProjectIdentification bean : ossComponentList) {
			String _ossName = avoidNull(bean.getOssName()).trim();
			int isAdminCheck = projectMapper.selectAdminCheckCnt(bean);
			
			if (!isEmpty(_ossName) && !"-".equals(_ossName) && !ossCheckParam.contains(_ossName) && isAdminCheck < 1) {
				ossCheckParam.add(_ossName);
			}
		}
		
		if (!ossCheckParam.isEmpty()) {
			OssMaster param = new OssMaster();
			param.setOssNames(ossCheckParam.toArray(new String[ossCheckParam.size()]));
			ossNickNameList = projectMapper.checkOssNickName(param);
			
			if (ossNickNameList != null) {
				for (OssMaster bean : ossNickNameList) {
					ossNickNameConvertMap.put(bean.getOssNickname().toUpperCase(), bean);
				}
			}
		}

		for (ProjectIdentification bean : ossComponentList) {
			if (ossNickNameConvertMap.containsKey(avoidNull(bean.getOssName()).trim().toUpperCase())) {
				bean.setOssName(ossNickNameConvertMap.get(avoidNull(bean.getOssName()).trim().toUpperCase()).getOssName());
			}
			
			// license nickname 체크
			if (CoConstDef.LICENSE_DIV_SINGLE.equals(bean.getLicenseDiv())) {
				String _licenseName = avoidNull(bean.getLicenseName()).trim();
				
				if (CoCodeManager.LICENSE_INFO_UPPER.containsKey(_licenseName.toUpperCase())) {
					LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_UPPER.get(_licenseName.toUpperCase());
					
					if (licenseMaster.getLicenseNicknameList() != null && !licenseMaster.getLicenseNicknameList().isEmpty()) {
						for (String s : licenseMaster.getLicenseNicknameList()) {
							if (_licenseName.equalsIgnoreCase(s)) {
								bean.setLicenseName(avoidNull(licenseMaster.getShortIdentifier(), licenseMaster.getLicenseNameTemp()));
								
								break;
							}
						}
					}
				}
			}
		}
		
		return ossComponentList;
	}

	@Override
	public List<List<ProjectIdentification>> convertLicenseNickName(
			List<List<ProjectIdentification>> ossComponentLicenseList) {
		if (ossComponentLicenseList != null) {
			for (List<ProjectIdentification> licenseList : ossComponentLicenseList) {
				for (ProjectIdentification licenseBean : licenseList) {
					String _licenseName = avoidNull(licenseBean.getLicenseName()).trim();
					if (CoCodeManager.LICENSE_INFO_UPPER.containsKey(_licenseName.toUpperCase())) {
						LicenseMaster licenseMaster = CoCodeManager.LICENSE_INFO_UPPER.get(_licenseName.toUpperCase());
						
						if (licenseMaster.getLicenseNicknameList() != null && !licenseMaster.getLicenseNicknameList().isEmpty()) {
							for (String s : licenseMaster.getLicenseNicknameList()) {
								if (_licenseName.equalsIgnoreCase(s)) {
									licenseBean.setLicenseName(avoidNull(licenseMaster.getShortIdentifier(), licenseMaster.getLicenseNameTemp()));
									
									break;
								}
							}
						}
					}
				}
			}
		}
		
		return ossComponentLicenseList;
	}

	private void validateAddWatcherPermission(Project project) {
		if (project == null || isEmpty(project.getPrjId())) {
			throw new AccessDeniedException("Project permission is required to add a watcher.");
		}

		Project targetProject = projectMapper.selectProjectMaster2(project.getPrjId());
		if (targetProject == null) {
			throw new AccessDeniedException("Project permission is required to add a watcher.");
		}

		String currentUserId = loginUserName();
		if (isEmpty(currentUserId)) {
			throw new AccessDeniedException("Project permission is required to add a watcher.");
		}
		project.setLoginUserName(currentUserId);

		if (CommonFunction.isAdmin() || currentUserId.equalsIgnoreCase(targetProject.getCreator())) {
			return;
		}

		Project watcherParam = new Project();
		watcherParam.setPrjId(project.getPrjId());
		List<Project> watcherList = projectMapper.selectWatchersList(watcherParam);
		boolean isWatcher = watcherList != null && watcherList.stream()
				.anyMatch(watcher -> currentUserId.equalsIgnoreCase(watcher.getPrjUserId()));
		if (!isWatcher) {
			throw new AccessDeniedException("Project permission is required to add a watcher.");
		}
	}

	@Override
	public String addWatcher(Project project) {
		validateAddWatcherPermission(project);

		String addWatcher = "";
		
		if (!isEmpty(project.getPrjId())) {
			if (!isEmpty(project.getPrjEmail())) {
				if (projectMapper.existsWatcherByEmail(project) == 0) { // 이미 추가된 watcher 체크
					projectMapper.insertWatcher(project); // watcher 추가
					
					// email 발송
					try {
						CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_WATCHER_INVATED);
						mailBean.setParamPrjId(project.getPrjId());
						mailBean.setParamUserId(project.getLoginUserName());
						mailBean.setParamEmail(project.getPrjEmail());
						
						CoMailManager.getInstance().sendMail(mailBean);
					} catch (Exception e) {
						log.error(e.getMessage(), e);
					}
				}
			} else {
				if (projectMapper.existsWatcherByUser(project) == 0) { // 이미 추가된 watcher 체크
					if (projectMapper.existsWatcherByUserDivistion(project) > 0) { // 이미 추가된 watcher 의 user division 이 변경된 경우
						projectMapper.updateWatcherDivision(project);
					} else {
						projectMapper.insertWatcher(project); // watcher 추가
					}
				}
			}
		}
		
		if (!isEmpty(project.getPrjUserId())) {
			T2Users userInfo = new T2Users();
			userInfo.setUserId(project.getPrjUserId());
			userInfo = userMapper.getUser(userInfo);
			addWatcher = project.getPrjDivision() + "/" + userInfo.getUserId();
		} else {
			addWatcher = project.getPrjEmail();
		}
		
		return addWatcher;
	}

	@Override
	public void removeWatcher(Project project) {
		projectMapper.removeWatcher(project);		
	}

	@Override
	public List<Project> copyWatcher(Project project) {
		return projectMapper.copyWatcher(project);
	}

	@Override
	public boolean existsWatcher(Project project) {
		boolean result = false;
		int i = projectMapper.existsWatcher(project);
		
		if (i > 0){
			result = true;
		}	
		
		return result;
	}

	/**
	 * 분석결과서 다운로드 3rd party 명칭 반환
	 */
	@Override
	public String getPartnerFormatName(String partnerId, boolean onlyName) {
		if (!isEmpty(partnerId)) {
			PartnerMaster param = new PartnerMaster();
			param.setPartnerId(partnerId);
			param = partnerMapper.selectPartnerMaster(param);

			if (param != null) {
				if (onlyName) {
					return avoidNull(param.getPartnerName());
				} else {
					return "(" + partnerId + ") " + avoidNull(param.getPartnerName());
				}
			}
		}
		return "";
	}

	// project model update
	@Override
	public void insertProjectModel(Project project) {
		projectMapper.updateDistributeTarget(project);
		projectMapper.deleteProjectModel(project);
		if (project.getModelList().size() > 0) {
			for (Project bean : project.getModelList()) {
				bean.setPrjId(project.getPrjId());
				bean.setModelName(bean.getModelName().trim().toUpperCase().replaceAll("\t", ""));
				projectMapper.insertProjectModel(bean);
			}
		}
	}

	@Override
	public void updatePublicYn(Project project) {
		projectMapper.updatePublicYn(project);
	}

	@Override
	public Map<String, Object> getProjectToAddList(OssComponents ossComponents) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		List<PartnerMaster> list = partnerMapper.getProjectToAddList(ossComponents);
		
		map.put("rows", list);
		
		return map;
	}

	@Override
	public Map<String, Object> getAddList(Project project) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		
		List<Project> list = projectMapper.selectAddList(project);
		if (CollectionUtils.isNotEmpty(list)) {
			List<Project> customList = new ArrayList<>();
			for (Project bean : list) {
				int existCnt = projectMapper.checkAddProject(project.getPrjId(), bean.getReferenceId(), project.getReferenceDiv());
				if (existCnt == 0) {
					customList.add(bean);
				}
			}
			list = customList;
		}
		map.put("rows", list);
		
		return map; 
	}

	@Override
	public boolean existsAddList(Project project) {
		boolean result = false;
		
		int i = projectMapper.existsAddList(project);

		if (i > 0){
			projectMapper.deleteAddList(project);
			
			result = true;
		}	
		
		return result;
	}

	@Override
	public void existsAddList(List<Project> addProjectList) {
		for (Project project : addProjectList) {
			int i = projectMapper.existsAddList2(project);
			if (i > 0){
				projectMapper.deleteAddList2(project);
			}
		}
	}
	
	@Override
	public void insertAddList(List<Project> project) {
		int idx = 1;
		for (Project p : project){
			p.setPrjRefIdx(idx++);
			projectMapper.insertAddList(p);
		}
	}
	
	@Override
	public Map<String, Object> identificationSubGrid(ProjectIdentification identification) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		try {
			List<ProjectIdentification> list = projectMapper.identificationSubGrid(identification);
			
			map.put("rows", list);
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
		
		return map;
	}

	@Override
	public List<ProjectIdentification> setMergeGridData(List<ProjectIdentification> gridData) {
		List<ProjectIdentification> tempData = new ArrayList<ProjectIdentification>();
		List<ProjectIdentification> resultGridData = new ArrayList<ProjectIdentification>();
		String groupColumn = "";
		
		for (ProjectIdentification info : gridData) {
			if (isEmpty(groupColumn)) {
				groupColumn = info.getOssName() + "-" + info.getOssVersion();
			}
			if (groupColumn.equals(info.getOssName() + "-" + info.getOssVersion())) {
				// 같은 groupColumn이면 데이터를 쌓음
				tempData.add(info);
			} else { // 다른 grouping
				setMergeData(tempData, resultGridData);
				groupColumn = info.getOssName() + "-" + info.getOssVersion();
				tempData.clear();
				tempData.add(info);
			}
		}
		
		setMergeData(tempData, resultGridData); // bom data의 loop가 끝났지만 tempData에 값이 있다면 해당 값도 merge를 함.
		
		return resultGridData;
	}
	
	public static void setMergeData(List<ProjectIdentification> tempData, List<ProjectIdentification> resultGridData){
		if (tempData.size() > 0) {
			Collections.sort(tempData, new Comparator<ProjectIdentification>() {
				@Override
				public int compare(ProjectIdentification o1, ProjectIdentification o2) {
					if (o1.getLicenseName().length() >= o2.getLicenseName().length()) { // license name이 같으면 bomList조회해온 순서 그대로 유지함. license name이 다르면 순서변경
						return 1;
					}else {
						return -1;
					}
				}
			});
			
			ProjectIdentification rtnBean = null;
			
			for (ProjectIdentification temp : tempData) {
				if (rtnBean == null) {
					rtnBean = temp;
					if (!isEmpty(rtnBean.getCopyrightText())) {
						List<String> rtnBeanCopyrights = Arrays.asList(rtnBean.getCopyrightText().split("\\n"));
						String mergedCopyrightText = rtnBeanCopyrights.stream().distinct().collect(Collectors.joining("\n"));
						rtnBean.setCopyrightText(mergedCopyrightText);
					}
					continue;
				}
				
				boolean mergeCheckFlag = isEmpty(temp.getOssName()) || "-".equals(temp.getOssName()) ? true : false;
				if (mergeCheckFlag) {
					boolean licenseSameFlag = false;
					List<String> tempLicenses = Arrays.asList(temp.getLicenseName().split(","));
					List<String> rtnBeanLicenses = Arrays.asList(rtnBean.getLicenseName().split(","));
					List<String> matchLicenses = tempLicenses.stream().filter(e -> rtnBeanLicenses.stream().anyMatch(Predicate.isEqual(e))).collect(Collectors.toList());
					
					if (!CollectionUtils.isEmpty(matchLicenses) && matchLicenses.size() == tempLicenses.size()) {
						licenseSameFlag = true;
					}
					
					if (isEmpty(temp.getOssName())) {
						if (!licenseSameFlag) {
							resultGridData.add(rtnBean);
							rtnBean = temp;
							continue;
						}
					} else {
						if (licenseSameFlag && temp.getDownloadLocation().equalsIgnoreCase(rtnBean.getDownloadLocation()) && temp.getHomepage().equalsIgnoreCase(rtnBean.getHomepage())) {
						} else {
							resultGridData.add(rtnBean);
							rtnBean = temp;
							continue;
						}
					}
				}
				
				// 동일한 oss name과 version일 경우 license 정보를 중복제거하여 merge 함.
				for (String licenseName : temp.getLicenseName().split(",")) {
					boolean equalFlag = false;
					
					for (String rtnLicenseName : rtnBean.getLicenseName().split(",")) {
						if (rtnLicenseName.equals(licenseName)) {
							equalFlag = true;
							break;
						}
					}
					
					if (!equalFlag) {
						rtnBean.setLicenseName(rtnBean.getLicenseName() + "," + licenseName);
					}
				}
				
				if (!isEmpty(temp.getCopyrightText())) {
					List<String> mergedCopyrights = new ArrayList<>();
					if (!isEmpty(rtnBean.getCopyrightText())) {
						mergedCopyrights.addAll(Arrays.asList(rtnBean.getCopyrightText().split("\\n")));
					}
					if (!isEmpty(rtnBean.getCopyrightText())) {
						mergedCopyrights.addAll(Arrays.asList(temp.getCopyrightText().split("\\n")));
					}
					if (mergedCopyrights != null && !mergedCopyrights.isEmpty()) {
						String mergedCopyrightText = mergedCopyrights.stream().distinct().collect(Collectors.joining("\n"));
						rtnBean.setCopyrightText(mergedCopyrightText);
					}
				}
				
				List<OssComponentsLicense> rtnComponentLicenseList = new ArrayList<OssComponentsLicense>();
				
				if (!CollectionUtils.isEmpty(temp.getOssComponentsLicenseList())) {
					for (OssComponentsLicense list : temp.getOssComponentsLicenseList()) {
						int equalsItemList = (int) rtnBean.getOssComponentsLicenseList()
															.stream()
															.filter(e -> list.getLicenseName().equals(e.getLicenseName())) // 동일한 licenseName을 filter
															.collect(Collectors.toList()) // return을 list로변환
															.size(); // 해당 list의 size
						
						if (equalsItemList == 0) {
							rtnComponentLicenseList.add(list);
						}
					}
					
					rtnBean.getOssComponentsLicenseList().addAll(rtnComponentLicenseList);
				}
				
				if (!rtnBean.getRefComponentId().contains(temp.getRefComponentId())) {
					rtnBean.setRefComponentId(rtnBean.getRefComponentId() + "," + temp.getRefComponentId());
				}
				
				if (!rtnBean.getRefDiv().contains(temp.getRefDiv())) {
					rtnBean.setRefDiv(rtnBean.getRefDiv() + "," + temp.getRefDiv());
				}

				if (!isEmpty(temp.getRestriction())) {
					for (String restriction : temp.getRestriction().split("\\n")) {
						if (!isEmpty(restriction) && !rtnBean.getRestriction().contains(restriction)) {
							if (!isEmpty(rtnBean.getRestriction())) {
								rtnBean.setRestriction(rtnBean.getRestriction() + "\\n" + restriction);
							} else {
								rtnBean.setRestriction(restriction);
							}
						}
					}
				}
				
				// 특정 tab에 해당 Data가 공란이고, 다른 tab에 해당 Data가 값이 작성되어 있을 경우 첫번째 발견되는 data를 넣어줌. (대상 downloadLocation, homepage, copyrightText)
				if (isEmpty(rtnBean.getDownloadLocation())) { 
					if (!isEmpty(temp.getDownloadLocation())) {
						rtnBean.setDownloadLocation(temp.getDownloadLocation());
					}
				}
				
				if (isEmpty(rtnBean.getHomepage())) {
					if (!isEmpty(temp.getHomepage())) {
						rtnBean.setHomepage(temp.getHomepage());
					}
				}
				
				if (isEmpty(rtnBean.getCopyrightText())) {
					if (!isEmpty(temp.getCopyrightText())) {
						rtnBean.setCopyrightText(temp.getCopyrightText());
					}
				}
				
				if (CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE.equals(temp.getObligationType())){
					rtnBean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE);
					rtnBean.setObligationLicense(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE);
					rtnBean.setPreObligationType(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE);
				} else if (CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY.equals(temp.getObligationType())){
					rtnBean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY);
					rtnBean.setObligationLicense(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY);
					rtnBean.setPreObligationType(CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY);
				} else if (CoConstDef.CD_DTL_OBLIGATION_NOTICE.equals(temp.getObligationType()) && ("").equals(avoidNull(rtnBean.getObligationType(), ""))){
					rtnBean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_NOTICE);
					rtnBean.setObligationLicense(CoConstDef.CD_DTL_OBLIGATION_NOTICE);
					rtnBean.setPreObligationType(CoConstDef.CD_DTL_OBLIGATION_NOTICE);
				} else if (CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK_SELECTED.equals(temp.getObligationType())) {
					rtnBean.setObligationType(CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK_SELECTED);
					rtnBean.setObligationLicense(CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK_SELECTED);
					rtnBean.setPreObligationType(CoConstDef.CD_DTL_OBLIGATION_NEEDSCHECK_SELECTED);
				}
				
				if (isEmpty(rtnBean.getDependencies())) {
					if (!isEmpty(temp.getDependencies())) {
						rtnBean.setDependencies(temp.getDependencies());
					}
				}
				
				if (CoConstDef.FLAG_NO.equals(rtnBean.getAdminCheckYn()) && CoConstDef.FLAG_YES.equals(temp.getAdminCheckYn())) {
					rtnBean.setComponentId(temp.getComponentId());
					rtnBean.setAdminCheckYn(temp.getAdminCheckYn());
				}
			}
			
			resultGridData.add(rtnBean);
		}
	}
	
	@Override
	public List<ProjectIdentification> setMergeGridDataByAndroid(List<ProjectIdentification> gridData) {
		List<ProjectIdentification> resultGridData = null;
		Map<String, ProjectIdentification> resultGridDataMap = new HashMap<>();
		String groupKey = "";
		
		for (ProjectIdentification grid : gridData) {
			groupKey = (grid.getOssName() + "_" + avoidNull(grid.getOssVersion())).toUpperCase();
			
			if (!resultGridDataMap.containsKey(groupKey)) {
				resultGridDataMap.put(groupKey, grid);
			} else {
				ProjectIdentification bean = resultGridDataMap.get(groupKey);
				for (String licenseName : grid.getLicenseName().split(",")) {
					boolean equalFlag = false;
					
					for (String rtnLicenseName : bean.getLicenseName().split(",")) {
						if (rtnLicenseName.trim().equals(licenseName.trim())) {
							equalFlag = true;
							break;
						}
					}
					
					if (!equalFlag) {
						bean.setLicenseName((bean.getLicenseName() + "," + licenseName).trim());
					}
				}
				resultGridDataMap.put(groupKey, bean);
			}
		}
		
		if (!resultGridDataMap.isEmpty()) {
			resultGridData = new ArrayList<>(resultGridDataMap.values());
		}
		
		return resultGridData;
	}

	@SuppressWarnings("unchecked")
	@Override
	public String checkValidData(Map<String, Object> map) {
		List<ProjectIdentification> mainData = (List<ProjectIdentification>) map.get("mainData");
		Map<String, Object> validData = (Map<String, Object>) map.get("validData");
		Map<String, Object> diffData = (Map<String, Object>) map.get("diffData");
		String messageCode = null;
		
		// Check 0: 기본 데이터 유무 확인 (mainData가 없거나 비어있는 경우)
		if (mainData == null || mainData.isEmpty()) {
			messageCode = "msg.project.no.binary";
			return messageCode;
		}
		
		// Check 1: OSS Name, OSS Version, License에 Warning message가 있는지 확인
		int errCnt = 0;
		if (validData != null && !validData.isEmpty()) {
			errCnt = validData.keySet().stream()
								.filter(c -> c.toUpperCase().contains("OSSNAME")
												|| c.toUpperCase().contains("OSSVERSION")
												|| c.toUpperCase().contains("LICENSENAME"))
								.collect(Collectors.toList())
								.size();
		}
		
		// Check 2: Binary Path이 공란인 Row 확인 (excludeYn != Y인 행만 체크)
		int emptyBinaryPathCnt = 0;
		emptyBinaryPathCnt = mainData.stream()
										.filter(c -> isEmpty(c.getBinaryName()) && !CoConstDef.FLAG_YES.equals(avoidNull(c.getExcludeYn(), CoConstDef.FLAG_NO)))
										.collect(Collectors.toList())
										.size();
		
		// Check 1 또는 2 중 하나라도 위반 시: Error Message Code 1 반환
		if (emptyBinaryPathCnt > 0 || errCnt > 0) {
			messageCode = "msg.project.download.notice";
			return messageCode;
		}
		
		// Check 3: 출력 조건을 만족하는 Binary가 있는지 확인 (BINARYNOTICE 메시지 확인)
		String ruleMsg = (String) T2CoValidationConfig.getInstance().getRuleAllMap().get("BINARY_NOTICE.NOTICE_PERMISSIVE.MSG");
		int validBinaryCnt = 0;
		if (ruleMsg != null && diffData != null) {
			validBinaryCnt = diffData.entrySet().stream()
									   .filter(c -> ((String) c.getValue()).equals(ruleMsg) && c.getKey().toUpperCase().contains("BINARYNOTICE"))
									   .collect(Collectors.toList())
									   .size();
		}
		
		// Check 3 위반 시: Error Message Code 2 반환
		if (validBinaryCnt == 0) {
			messageCode = "msg.project.no.binary";
		}
		
		return messageCode;
	}
	
	@Override
	public String makeNoticeFileContents(Map<String, Object> paramMap) {
		Map<String, List<ProjectIdentification>> resultData = getMergedBinaryData(paramMap);
		Map<String, Object> model = new HashMap<String, Object>();
		
		model.put("templateURL", CoCodeManager.getCodeExpString(CoConstDef.CD_NOTICE_DEFAULT, CoConstDef.CD_DTL_SUPPLMENT_NOTICE_HTML_TEMPLATE));
		model.put("noticeData", resultData);
		
		return CommonFunction.VelocityTemplateToString(model);
	}
	
	@Override
	public String makeZipFileId(Map<String, Object> paramMap, Project project) {
		String fileId = "";
		String filePath = CommonFunction.emptyCheckProperty("common.public_supplement_notice_path", "/supplement_notice") + "/" + project.getPrjId();
		File dir = new File(filePath);
		
		if (dir.exists()) {  // 전체 삭제 예쩡( html file은 제외함)
			for (File item : dir.listFiles()) {
				if (!item.isDirectory() && item.getName().contains(".html")){
					item.delete();
				} else if (item.isDirectory()) {
					CommonFunction.removeAll(item); // 하위폴더, file 전체 삭제
				}
			}
		}
		
		String LicensesfilePath = filePath + "/needtoadd-notice/LICENSES";
		dir = new File(LicensesfilePath);
		dir.mkdirs();
		
		Map<String, List<ProjectIdentification>> mergedBinaryData = getMergedBinaryData(paramMap);
		List<String> ObligationNoticeLicenseList = new ArrayList<String>();
		
		for (List<ProjectIdentification> bean : mergedBinaryData.values()) { // Licenses proc
			for (ProjectIdentification p : bean) {
				for (String licenseName : p.getLicenseName().split(",")) {
					if (!ObligationNoticeLicenseList.contains(licenseName)) {
						LicenseMaster licenseBean = CoCodeManager.LICENSE_INFO_UPPER.get(licenseName.toUpperCase());
						
						if (CoConstDef.FLAG_YES.equals(licenseBean.getObligationNotificationYn())) {
							String LICENSEFileName = avoidNull(licenseBean.getShortIdentifier(), "");
							
							if (isEmpty(LICENSEFileName)) {
								LICENSEFileName = "LicenseRef-"+licenseBean.getLicenseName().replaceAll("\\(", "-").replaceAll("\\)", "").replaceAll(" ", "-").replaceAll("--", "-");
							}
							
							FileUtil.writeFile(LicensesfilePath, LICENSEFileName+".txt", licenseBean.getLicenseText());
							ObligationNoticeLicenseList.add(licenseName);
						}
					}
				}
			}
		}
		
		String binaryDirPath = filePath + "/needtoadd-notice";
		
		for (String binaryPath : mergedBinaryData.keySet()) { // Binary proc
			Map<String, Object> model = new HashMap<String, Object>();
			model.put("templateURL", CoCodeManager.getCodeExpString(CoConstDef.CD_NOTICE_DEFAULT, CoConstDef.CD_DTL_SUPPLMENT_NOTICE_TXT_TEMPLATE));
			model.put("noticeData", mergedBinaryData.get(binaryPath));
			
			String contents = CommonFunction.VelocityTemplateToString(model);
			contents = HtmlUtils.htmlUnescape(contents);
			for (String path : binaryPath.split(",")) {
				String fileName = "";
				String binaryFilePath = binaryDirPath;
				
				if (path.contains("/")) {
					File f = new File(binaryFilePath + "/" + path);
					fileName = f.getName();
					File parentFile = f.getParentFile();
					if (parentFile != null) {
						binaryFilePath = parentFile.toString();
						f = new File(binaryFilePath);
						f.mkdirs(); // path전체의 directory 생성
					} else {
						fileName = path;	
					}
				} else {
					fileName = path;
				}
				
				FileUtil.writeFile(binaryFilePath, fileName, contents);
			}
		}
		
		try {
			String zipFileName = "needtoadd-notice_"+CommonFunction.getCurrentDateTime("yyMMdd")+".zip";
			FileUtil.zip(binaryDirPath, filePath, zipFileName, null);
			fileId = fileService.registFileDownload(filePath, zipFileName, zipFileName);
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
		
		return fileId;
	}
	
	@Override
	public String makeSupplementFileId(String contents, Project project) {
		String fileName = CommonFunction.getNoticeFileName(project.getPrjId(), project.getPrjName(), project.getPrjVersion(), "needtoadd-notice",  DateUtil.getCurrentDateTime(DateUtil.DATE_HMS_PATTERN), "html");
		String filePath = CommonFunction.emptyCheckProperty("common.public_supplement_notice_path", "/supplement_notice") + "/" + project.getPrjId();
		String fileId = "";
		
		File fileDir = new File(filePath);
		
		if (fileDir.exists()) {
			for (File f : fileDir.listFiles()) {
				if (f.getName().contains(".html")) {
					if (f.delete()) {
						log.debug(filePath + "/" + f.getName() + " is delete success.");
					} else {
						log.debug(filePath + "/" + f.getName() + " is delete failed.");
					}
				}
			}
		}
		
		if (FileUtil.writeFile(filePath, fileName, contents)) {
			// 파일 등록
			fileId = fileService.registFileDownload(filePath, fileName, fileName);
		}

		return fileId;
	}

	@Override
	@SuppressWarnings("unchecked")
	public Map<String, Object> applyAndroidIdentificationGridData(ProjectIdentification identification, Map<String, Object> map) {
		return applyAndroidIdentificationGridData(identification, map, false);
	}

	@Override
	@SuppressWarnings("unchecked")
	public Map<String, Object> applyAndroidIdentificationGridData(ProjectIdentification identification, Map<String, Object> map, boolean forSupplementNotice) {
		if (map == null) {
			return null;
		}

		List<String> noticeBinaryList = null;
		List<String> existsBinaryName = null;

		if (!isEmpty(identification.getReferenceId())) {
			// 다른 project에서 load하는 경우
			if (CoConstDef.FLAG_YES.equals(identification.getLoadFromAndroidProjectFlag())) {
				if (!isEmpty(identification.getAndroidNoticeFileId())) {
					log.info("identification.getAndroidNoticeFileId() : OK");
					noticeBinaryList = CommonFunction.getNoticeBinaryList(fileService.selectFileInfoById(identification.getAndroidNoticeFileId()));
				}

				if (!isEmpty(identification.getAndroidResultFileId())) {
					List<String> removedCheckList = null;
					List<OssComponents> addCheckList = null;
					log.info("identification.getAndroidResultFileId() : OK");

					T2File resultFileInfo = fileService.selectFileInfoById(identification.getAndroidResultFileId());
					existsBinaryName = CommonFunction.getExistsBinaryNames(resultFileInfo);

					List<String> _checkExistsBinaryName = new ArrayList<>();
					List<ProjectIdentification> _list = (List<ProjectIdentification>) map.get("mainData");

					for (ProjectIdentification bean : _list) {
						if (!isEmpty(bean.getBinaryName())) {
							_checkExistsBinaryName.add(bean.getBinaryName());
						}
					}

					Map<String, Object> _resultFileInfoMap = CommonFunction.getAndroidResultFileInfo(resultFileInfo,
							_checkExistsBinaryName);

					if (_resultFileInfoMap.containsKey("removedCheckList")) {
						removedCheckList = (List<String>) _resultFileInfoMap.get("removedCheckList");
					}

					if (_resultFileInfoMap.containsKey("addCheckList")) {
						addCheckList = (List<OssComponents>) _resultFileInfoMap.get("addCheckList");
					}

					if (removedCheckList != null) {
						for (ProjectIdentification bean : _list) {
							if (removedCheckList.contains(bean.getBinaryName())) {
								bean.setExcludeYn(CoConstDef.FLAG_YES);
							}
						}
					}

					if (addCheckList != null) {
						try {
							OssComponentUtil.getInstance().makeOssComponent(addCheckList, true);
						} catch (IllegalAccessException | InstantiationException | InvocationTargetException
								| NoSuchMethodException e) {
							log.error(e.getMessage());
						}

						for (OssComponents bean : addCheckList) {
							ProjectIdentification _tempBean = new ProjectIdentification();
							_tempBean.setBinaryName(bean.getBinaryName());
							_tempBean.setFilePath(bean.getFilePath());
							_tempBean.setBinaryNotice(bean.getBinaryNotice());
							_tempBean.setOssName(bean.getOssName());
							_tempBean.setOssVersion(bean.getOssVersion());
							_tempBean.setLicenseName(bean.getLicenseName());
							_tempBean.setDownloadLocation(bean.getDownloadLocation());
							_tempBean.setHomepage(bean.getHomepage());
							_tempBean.setCopyrightText(bean.getCopyrightText());
							_tempBean.setExcludeYn(bean.getExcludeYn());
							_tempBean.setEditable(CoConstDef.FLAG_YES);

							_list.add(_tempBean);
						}
					}

					map.replace("mainData", _list);
				}
			} else {
				Project prjInfo = projectService.getProjectBasicInfo(identification.getReferenceId());

				if (prjInfo != null) {
					if (!isEmpty(prjInfo.getSrcAndroidNoticeFileId())) {
						noticeBinaryList = CommonFunction.getNoticeBinaryList(fileService.selectFileInfoById(prjInfo.getSrcAndroidNoticeFileId()));
					}

					if (isEmpty(prjInfo.getSrcAndroidNoticeFileId()) && !isEmpty(prjInfo.getSrcAndroidNoticeXmlId())) {
						noticeBinaryList = CommonFunction.getNoticeBinaryList(fileService.selectFileInfoById(prjInfo.getSrcAndroidNoticeXmlId()));
					}

					if (!isEmpty(prjInfo.getSrcAndroidResultFileId())) {
						existsBinaryName = CommonFunction.getExistsBinaryNames(fileService.selectFileInfoById(prjInfo.getSrcAndroidResultFileId()));
					}
				}
			}
		}

		T2CoProjectValidator pv = new T2CoProjectValidator();
		pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_ANDROID);
		pv.setCheckForAdmin(forSupplementNotice);
		pv.setAppendix("projectId", avoidNull(identification.getReferenceId()));
		pv.setAppendix("mainList", (List<ProjectIdentification>) map.get("mainData"));
		pv.setAppendix("subListMap", (Map<String, List<ProjectIdentification>>) map.get("subData"));

		if (noticeBinaryList != null) {
			pv.setAppendix("noticeBinaryList", noticeBinaryList);
		}

		if (existsBinaryName != null) {
			pv.setAppendix("existsResultBinaryName", existsBinaryName);
		}

		T2CoValidationResult vr = pv.validate(new HashMap<>());

		if (!vr.isValid() || !vr.isDiff() || vr.hasInfo()) {
			map.replace("mainData", CommonFunction.identificationSortByValidInfo((List<ProjectIdentification>) map.get("mainData"), vr.getValidMessageMap(), vr.getDiffMessageMap(), vr.getInfoMessageMap(), false, true));
			if (!vr.isValid()) {
				map.put("validData", vr.getValidMessageMap());
			}
			if (!vr.isDiff()) {
				map.put("diffData", vr.getDiffMessageMap(true));
			}
			if (vr.hasInfo()) {
				map.put("infoData", vr.getInfoMessageMap());
			}
		}

		return map;
	}
	
	@Override
	public String getSupplementNoticeFileId(String prjId, String zipFlag) throws Exception {
		Project project = new Project();
		project.setPrjId(prjId);

		Project projectDetail = getProjectDetail(project);
		if (projectDetail == null) {
			throw new CProjectNotFoundException("Project not found.");
		}

		ProjectIdentification identification = new ProjectIdentification();
		identification.setReferenceId(prjId);
		identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID);

		Map<String, Object> result = getIdentificationGridList(identification, true);
		result = applyAndroidIdentificationGridData(identification, result, true);
		String validMsg = checkValidData(result);

		if (!isEmpty(validMsg)) {
			throw new IllegalArgumentException(validMsg);
		}

		String fileId;
		if (CoConstDef.FLAG_YES.equals(zipFlag)) {
			fileId = makeZipFileId(result, projectDetail);
		} else {
			String contents = makeNoticeFileContents(result);
			fileId = makeSupplementFileId(contents, projectDetail);
		}

		if (isEmpty(fileId)) {
			throw new CSupplementNoticeGenerationException("Failed to generate supplement notice file. Please verify that the project contains valid binary components.");
		}

		return fileId;
	}
	
	@SuppressWarnings("unchecked")
	public Map<String, List<ProjectIdentification>> getMergedBinaryData(Map<String, Object> paramMap){
		List<ProjectIdentification> mainData = (List<ProjectIdentification>) paramMap.get("mainData");
		Map<String, Object> diffData = (Map<String, Object>) paramMap.get("diffData");
		String ruleMsg = (String) T2CoValidationConfig.getInstance().getRuleAllMap().get("BINARY_NOTICE.NOTICE_PERMISSIVE.MSG");
		
		List<String> gridIdList = diffData.entrySet()
											.stream()
											.filter(c -> ((String) c.getValue()).equals(ruleMsg))
											.map(c -> ((String) c.getKey()).split("\\.")[1])
											.collect(Collectors.toList());
		
		mainData = mainData.stream()
							.filter(c -> gridIdList.contains(c.getGridId()))
							.sorted(Comparator.comparing((ProjectIdentification p) -> p.getBinaryName()))
							.collect(Collectors.toList());
		
		Map<String, List<ProjectIdentification>> binaryMergeData = new HashMap<String, List<ProjectIdentification>>();
		Map<String, String> binaryOssKeyMap = new HashMap<String, String>();
		List<String> mergeOssCheckList = new ArrayList<>();
		Map<String, List<String>> mergeLicenseCheckList = new HashMap<>();
		
		for (ProjectIdentification bean : mainData) {
			boolean licenseDuplicateFlag = false;
			List<ProjectIdentification> _list = new ArrayList<>();
			String _oldKey = null;
			String key = bean.getOssName() + "|" + bean.getOssVersion() + "|" + bean.getLicenseName();
			String licenseName = "";
			
			String _key = (bean.getBinaryName() + "|" + bean.getOssName() + "|" + licenseName).toUpperCase();
			if (!mergeOssCheckList.contains(_key)) {
				mergeOssCheckList.add(_key);
			} else {
				continue;
			}
			
			List<String> duplicateCheckList = new ArrayList<>();
			List<ProjectIdentification> deduplicateComponentLicenseList = new ArrayList<>();
			
			if (binaryMergeData.containsKey(bean.getBinaryName())) { // binaryPath 기준으로 merge
				_list = binaryMergeData.get(bean.getBinaryName());
				_oldKey = binaryOssKeyMap.get(bean.getBinaryName());
				
				if (_list != null) {
					for (ProjectIdentification license : bean.getComponentLicenseList()) {
						if (!duplicateCheckList.contains(license.getLicenseName())) {
							duplicateCheckList.add(license.getLicenseName());
							deduplicateComponentLicenseList.add(license);
						}
						
						LicenseMaster licenseBean = CoCodeManager.LICENSE_INFO_UPPER.get(license.getLicenseName().toUpperCase());
						if (licenseBean != null) {
							license.setLicenseText(avoidNull(licenseBean.getLicenseText()));
							license.setAttribution(avoidNull(licenseBean.getAttribution()));
							license.setObligationType(CoConstDef.FLAG_YES.equals(licenseBean.getObligationNotificationYn()) ? CoConstDef.CD_DTL_OBLIGATION_NOTICE : "");
							
							if (CoConstDef.FLAG_YES.equals(licenseBean.getObligationNotificationYn())) {
								if (!isEmpty(licenseName)) {
									licenseName += ",";
								}
								
								licenseName += license.getLicenseName();
							}
						}
					}
					
					if (mergeLicenseCheckList.containsKey(bean.getBinaryName())) {
						List<String> licenseList = mergeLicenseCheckList.get(bean.getBinaryName());
						if (licenseList.contains(licenseName)) {
							licenseDuplicateFlag = true;
						} else {
							licenseList.add(licenseName);
							mergeLicenseCheckList.put(bean.getBinaryName(), licenseList);
						}
					}
					
					OssMaster ossBean = CoCodeManager.OSS_INFO_UPPER.get((bean.getOssName() +"_"+ avoidNull(bean.getOssVersion())).toUpperCase());
					bean.setAttribution(ossBean != null ? avoidNull(ossBean.getAttribution())  : "");
					bean.setLicenseName(licenseName);
					if (!licenseDuplicateFlag) {
						bean.setDeduplicatedComponentLicenseList(deduplicateComponentLicenseList);
					}
					
					_list.add(bean);
					
					binaryMergeData.replace(bean.getBinaryName(), _list);
					String str = CommonFunction.mergedString(_oldKey, key, _oldKey.compareTo(key), ",");
					binaryOssKeyMap.put(bean.getBinaryName(), str);
				}
			} else {
				for (ProjectIdentification license : bean.getComponentLicenseList()) {
					if (!duplicateCheckList.contains(license.getLicenseName())) {
						duplicateCheckList.add(license.getLicenseName());
						deduplicateComponentLicenseList.add(license);
					}
					
					LicenseMaster licenseBean = CoCodeManager.LICENSE_INFO_UPPER.get(license.getLicenseName().toUpperCase());
					if (licenseBean != null) {
						license.setLicenseText(avoidNull(licenseBean.getLicenseText()));
						license.setAttribution(avoidNull(licenseBean.getAttribution()));
						license.setObligationType(CoConstDef.FLAG_YES.equals(licenseBean.getObligationNotificationYn()) ? CoConstDef.CD_DTL_OBLIGATION_NOTICE : "");

						if (CoConstDef.FLAG_YES.equals(licenseBean.getObligationNotificationYn())) {
							if (!isEmpty(licenseName)) {
								licenseName += ",";
							}
							
							licenseName += license.getLicenseName();
						}
					}
				}
				
				List<String> licenseList = new ArrayList<>();
				licenseList.add(licenseName);
				mergeLicenseCheckList.put(bean.getBinaryName(), licenseList);
				
				OssMaster ossBean = CoCodeManager.OSS_INFO_UPPER.get((bean.getOssName() +"_"+ avoidNull(bean.getOssVersion())).toUpperCase());
				
				bean.setAttribution(ossBean != null ? avoidNull(ossBean.getAttribution())  : "");
				bean.setLicenseName(licenseName);
				bean.setDeduplicatedComponentLicenseList(deduplicateComponentLicenseList);
				
				_list.add(bean);
				
				binaryMergeData.put(bean.getBinaryName(), _list);
				binaryOssKeyMap.put(bean.getBinaryName(), key);
			}
		}
		
		Map<String, List<ProjectIdentification>> resultData = new HashMap<String, List<ProjectIdentification>>();
		
		List<String> valuesList = binaryOssKeyMap.values().stream().distinct().collect(Collectors.toList());
		
		Map<String, String> collect = valuesList.stream()
										.collect(Collectors.toMap(Function.identity(), v -> binaryOssKeyMap.entrySet().stream()
												.filter(entry -> Objects.equals(v, entry.getValue()))
												.map(Map.Entry<String, String>::getKey)
												.reduce("", (s1, s2) -> isEmpty(s1) ? s2 : s1 + "," + s2)));
		
		for (String binaryNameList : collect.values()) {
			for (String binaryName : binaryMergeData.keySet()) {
				int matchCnt = Arrays.asList(binaryNameList.split(",")).stream().filter(s -> s.equals(binaryName)).collect(Collectors.toList()).size();
				
				if (matchCnt > 0) {
					resultData.put(binaryNameList, binaryMergeData.get(binaryName));
					
					break;
				}
			}
		}
		
		return resultData;
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public List<Map<String, String>> getBomCompare(List<ProjectIdentification> beforeBomList, List<ProjectIdentification> afterBomList, String flag)
			throws Exception {
		Map<String, Object> addList = new HashMap<String, Object>();
		Map<String, Object> deleteList = new HashMap<String, Object>();
		
		List<Map<String, String>> returnList = new ArrayList<Map<String, String>>();
		
		// bom compare 대상 추출 하기 전에 완전일치하는 대상은 제외하고 처리함 ?
		// bflist loop -> aflist와 ossname & oss version이 완전 일치하는 대상은 제거함.
		// aflist loop -> bflist와 ossname & oss version이 완전 일치하는 대상은 제거함.
		// 이후 delete / change / add 대상 추출함.
		
		List<ProjectIdentification> filteredBeforeBomList = beforeBomList.stream()
																		.filter(bf-> afterBomList.stream()
																				.noneMatch(af -> {
																						String bfKey = generateNormalizedKey(bf);
																						String afKey = generateNormalizedKey(af);
																			            return bfKey.equalsIgnoreCase(afKey);
																				})
																		).collect(Collectors.toList());
//		filteredBeforeBomList = filteredBeforeBomList.stream().filter(e -> !isEmpty(e.getOssName()) && !e.getOssName().equals("-")).collect(Collectors.toList());
		
		List<ProjectIdentification> filteredAfterBomList = afterBomList.stream()
																		.filter(af-> beforeBomList.stream()
																				.noneMatch(bf -> {
																					String afKey = generateNormalizedKey(af);
																					String bfKey = generateNormalizedKey(bf);
																		            return afKey.equalsIgnoreCase(bfKey);
																			})
																		).collect(Collectors.toList());
//		filteredAfterBomList = filteredAfterBomList.stream().filter(e -> !isEmpty(e.getOssName()) && !e.getOssName().equals("-")).collect(Collectors.toList());
		
		// status > add
		int addchk = 0;
		for (ProjectIdentification after : filteredAfterBomList) {
			String ossName = after.getOssName();
			int addTargetCnt = filteredBeforeBomList.stream().filter(before -> (before.getOssName()).equals(ossName)).collect(Collectors.toList()).size();
			
			if (addTargetCnt == 0) {
				Map<String, String> addMap = new HashMap<String, String>();
				
				String afterossname = after.getOssName();
				String version = avoidNull(after.getOssVersion(), "");
				
				if (!version.equals("")) {
					afterossname += " (" + version + ")";
				}
				
				String afterlicense = after.getLicenseName();
				
				if (flag.equals("list")) {
					afterossname = changeStyle("add", afterossname);
					afterlicense = changeStyle("add", getLicenseNameSort(afterlicense.trim()));
				}
				
				addMap.put("status", "add");
				addMap.put("beforeossname", "");
				addMap.put("beforelicense", "");
				addMap.put("afterossname", afterossname);
				addMap.put("afterlicense", afterlicense);
				addList.put(getCompareKey(after), addMap);
				
				addchk++;
			}	
		}
		
		if (addchk > 0) {
			for (String key : addList.keySet()) {
				returnList.add((Map<String, String>) addList.get(key));
			}
		}
				
		// status > delete
		int deletechk = 0;
		for (ProjectIdentification before : filteredBeforeBomList) {
			String ossName = before.getOssName();
			List<ProjectIdentification> afterList = filteredAfterBomList.stream().filter(after -> (after.getOssName()).equals(ossName)).collect(Collectors.toList());
			
			if (afterList.size() == 0) {
				Map<String, String> deleteMap = new HashMap<String, String>();
				
				String beforeossname = before.getOssName();
				String version = avoidNull(before.getOssVersion(), "");
				
				if (!version.equals("")) {
					beforeossname += " (" + version + ")";
				}
				
				String beforelicense = before.getLicenseName();
				
				if (flag.equals("list")) {
					beforeossname = changeStyle("delete", beforeossname);
					beforelicense = changeStyle("delete", getLicenseNameSort(beforelicense.trim()));
				}
				
				deleteMap.put("status", "delete");
				deleteMap.put("beforeossname", beforeossname);
				deleteMap.put("beforelicense", beforelicense);
				deleteMap.put("afterossname", "");
				deleteMap.put("afterlicense", "");
				deleteList.put(getCompareKey(before), deleteMap);
				
				deletechk++;
			}
		}
		
		if (deletechk > 0) {
			for (String key : deleteList.keySet()) {
				returnList.add((Map<String, String>) deleteList.get(key));
			}
		}
		
		// status > change
		int changechk = 0;
		if (filteredBeforeBomList.size() > 0 && filteredAfterBomList.size() > 0) {
			List<ProjectIdentification> beforeBomResult = new ArrayList<ProjectIdentification>();
			
			int chk = 0;
			
			for (ProjectIdentification beforeBomCheckVO : filteredBeforeBomList) {
				ProjectIdentification addBeforeBomVO = new ProjectIdentification();
				addBeforeBomVO.setOssName(beforeBomCheckVO.getOssName());
				if (avoidNull(beforeBomCheckVO.getOssVersion(), "").equals("")) {
					addBeforeBomVO.setOssVersion(beforeBomCheckVO.getOssName());
				}else {
					addBeforeBomVO.setOssVersion(beforeBomCheckVO.getOssName() + "("+ beforeBomCheckVO.getOssVersion() + ")");
				}
				addBeforeBomVO.setLicenseName(getLicenseNameSort(avoidNull(beforeBomCheckVO.getLicenseName().trim(), "N/A")));
									
				if (beforeBomResult.size() > 0) {
					for (int j=0; j<beforeBomResult.size(); j++) {
						ProjectIdentification piVO = beforeBomResult.get(j);
						if (addBeforeBomVO.getOssName().equals(piVO.getOssName())) {
							ProjectIdentification changePIVO = new ProjectIdentification();
							changePIVO.setOssName(piVO.getOssName());
							changePIVO.setOssVersion(ossCheck("ossName", piVO.getOssVersion(), piVO.getLicenseName(), addBeforeBomVO.getOssVersion(), addBeforeBomVO.getLicenseName()));
							changePIVO.setLicenseName(ossCheck("licenseName", piVO.getOssVersion(), piVO.getLicenseName(), addBeforeBomVO.getOssVersion(), addBeforeBomVO.getLicenseName()));
							beforeBomResult.add(changePIVO);
							beforeBomResult.remove(j);
							chk++;
						}
					}
				}
				
				if (chk == 0) {
					beforeBomResult.add(addBeforeBomVO);
				}
				chk = 0;
			}
			
			List<ProjectIdentification> afterBomResult = new ArrayList<ProjectIdentification>();
			
			for (ProjectIdentification afterBomCheckVO : filteredAfterBomList) {
				ProjectIdentification addAfterBomVO = new ProjectIdentification();
				addAfterBomVO.setOssName(afterBomCheckVO.getOssName());
				if (avoidNull(afterBomCheckVO.getOssVersion(), "").equals("")) {
					addAfterBomVO.setOssVersion(afterBomCheckVO.getOssName());
				}else {
					addAfterBomVO.setOssVersion(afterBomCheckVO.getOssName() + "(" + avoidNull(afterBomCheckVO.getOssVersion(), "N/A") + ")");
				}
				addAfterBomVO.setLicenseName(getLicenseNameSort(avoidNull(afterBomCheckVO.getLicenseName().trim(), "N/A")));
				
				if (afterBomResult.size() > 0) {
					for (int j=0; j<afterBomResult.size(); j++) {
						ProjectIdentification piVO = afterBomResult.get(j);
						if (addAfterBomVO.getOssName().equals(piVO.getOssName())) {
							ProjectIdentification changePIVO = new ProjectIdentification();
							changePIVO.setOssName(addAfterBomVO.getOssName());
							changePIVO.setOssVersion(ossCheck("ossName", piVO.getOssVersion(), piVO.getLicenseName(), addAfterBomVO.getOssVersion(), addAfterBomVO.getLicenseName()));
							changePIVO.setLicenseName(ossCheck("licenseName", piVO.getOssVersion(), piVO.getLicenseName(), addAfterBomVO.getOssVersion(), addAfterBomVO.getLicenseName()));
							afterBomResult.add(changePIVO);
							afterBomResult.remove(j);
							chk++;
						}
					}
				}
				
				if (chk == 0) {
					afterBomResult.add(addAfterBomVO);
				}
				chk = 0;
			}
			
			for (ProjectIdentification beforeResult : beforeBomResult) {
				for (ProjectIdentification afterResult : afterBomResult) {
					if (beforeResult.getOssName().equals(afterResult.getOssName())) {
						if (!beforeResult.getOssVersion().equals(afterResult.getOssVersion()) || !beforeResult.getLicenseName().equals(afterResult.getLicenseName())) {
							Map<String, String> map = new HashMap<String, String>();
							map.put("status", "change");
							if (flag.equals("list")) {
								map.put("beforeossname", changeStyle("change", beforeResult.getOssVersion()));
								map.put("beforelicense", changeStyle("change", beforeResult.getLicenseName()));
								map.put("afterossname", changeStyle("change", afterResult.getOssVersion()));
								map.put("afterlicense", changeStyle("change", afterResult.getLicenseName()));
							}else {
								map.put("beforeossname", beforeResult.getOssVersion());
								map.put("beforelicense", beforeResult.getLicenseName());
								map.put("afterossname", afterResult.getOssVersion());
								map.put("afterlicense", afterResult.getLicenseName());
							}
							
							returnList.add(map);
							
							changechk++;
						}
					}
				}
			}
		}
		
		if (addchk == 0 && deletechk == 0 && changechk == 0) {
			Map<String, String> map = new HashMap<String, String>();
			map.put("status", "Same");
			returnList.add(map);
		}
		
		return returnList;
	}


	private String generateNormalizedKey(ProjectIdentification bean) {
		String rawLicense = bean.getLicenseName() != null ? bean.getLicenseName() : "";
	    String sortedLicense = getLicenseNameSort(rawLicense.trim());
	    String cleanLicense = sortedLicense.replaceAll("\\s+", "");
	    return bean.getOssName() + "||" + bean.getOssVersion() + "||" + cleanLicense;
	}

	private String getCompareKey(ProjectIdentification param) {
		return (param.getOssName() + "|" + avoidNull(param.getOssVersion(), "") + "|" + param.getLicenseName()).toLowerCase();
	}
	
	private static String changeStyle(String flag, String text) {
		String returnVal = "";
		
		if (flag.equals("delete")){
			returnVal = "<span style=\"background-color:#FFCCCC;\">" + text + "</span>";
		}else if (flag.equals("change") || flag.equals("add")){
			returnVal = "<span style=\"background-color:yellow;\">" + text + "</span>";
		}

		return returnVal;
	}
	
	private String getLicenseNameSort(String licenseName) {
		if (isEmpty(licenseName)) {
	        return "";
	    }
		String[] splitLicenseNm = Arrays.stream(licenseName.split(",")).map(String::trim).toArray(String[]::new);
		Arrays.sort(splitLicenseNm);
		return String.join(", ", splitLicenseNm);
	}
	
	private String ossCheck(String flag, String ossNameVersion, String ossLicenseName, String ossNameVersion2, String ossLicenseName2) {
		String splitOssNameVersion[] = ossNameVersion.split("/");
		
		int count = splitOssNameVersion.length;
		
		if (flag.equals("ossName")) {
			int cnt = 0;
			
			for (int i=0; i<count; i++) {
				if (splitOssNameVersion[i].trim().equals(ossNameVersion2)) {
					cnt++;
				}
			}
			
			if (cnt > 0) {
				return ossNameVersion;
			} else {
				return ossNameVersion + " / " + ossNameVersion2;
			}
		} else {
			String licenseNmArr1[] = ossLicenseName.split(" / ");
			int chk = 0;
			boolean chkFlag = false;
			
			if (count == licenseNmArr1.length) {
				chkFlag = true;
				
				for (int i=0; i<count; i++) {
					if (splitOssNameVersion[i].trim().equals(ossNameVersion2)) {
						List<String> mergeList = new ArrayList<>();
						List<String> licenseNmChk1 = Arrays.asList(licenseNmArr1[i].split(","));
						List<String> licenseNmChk2 = Arrays.asList(ossLicenseName2.split(","));
						
						for (String chk1 : licenseNmChk1) {
							boolean equalsFlag = false;
							
							for (String chk2 : licenseNmChk2) {
								if (chk1.trim().equalsIgnoreCase(chk2.trim())) {
									equalsFlag = true;
									break;
								}
							}
							
							if (!equalsFlag) {
								for (String chk2 : licenseNmChk2) {
									mergeList.add(chk2.trim());
								}
								mergeList.add(chk1.trim());
							}
						}
						
						if (mergeList.size() > 0) {
							mergeList = mergeList.stream().distinct().collect(Collectors.toList());
							
							String str = "";
							for (int j=0; j<mergeList.size(); j++) {
								str += mergeList.get(j);
								if (j < mergeList.size()-1) {
									str += ", ";
								}
							}
							licenseNmArr1[i] = str;
							chk++;
						}
					}
				}
			}
			
			if (chk > 0 || chkFlag) {
				String strMerge = "";
				for (int i=0; i<licenseNmArr1.length; i++) {
					strMerge += licenseNmArr1[i];
					if (i<licenseNmArr1.length-1) {
						strMerge += " / ";
					}
				}
				
				int cnt = 0;
				for (int i=0; i<count; i++) {
					if (splitOssNameVersion[i].trim().equals(ossNameVersion2)) {
						cnt++;
					}
				}
				
				if (cnt == 0) {
					return strMerge + " / " + ossLicenseName2;
				} else {
					return strMerge;
				}
			} else {
				return ossLicenseName + " / " + ossLicenseName2;
			}
		}
	}

	@Override
	public void deleteStatisticsMostUsedInfo(Project project) {
		projectMapper.deleteStatisticsMostUsedInfo(project);
	}
	
	@SuppressWarnings("unchecked")
	@Override
	@Transactional
	public void addPartnerData(Project project) {
		{
			Project projectSubStatus = new Project();
			projectSubStatus.setPrjId(project.getPrjId());
			projectSubStatus.setIdentificationSubStatusPartner(CoConstDef.FLAG_YES);
			
			// 최초 저장시에만 상태 변경
			// row count가 0이어도 사용자가 한번이라도 저장하면 progress 상태로 인지되어야함
			if (isEmpty(project.getIdentificationStatus())) {
				projectSubStatus.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
			}
			
			projectSubStatus.setModifier(projectSubStatus.getLoginUserName());
			projectMapper.updateProjectMaster(projectSubStatus);
		}
		
		OssComponents component = new OssComponents();
		component.setReferenceId(project.getRefPartnerId());
		component.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM);
		
		// select partner Data
		Map<String, Object> resultMap = getPartnerOssList(component);
		List<OssComponents> partnerList = (List<OssComponents>) resultMap.get("rows");
		
		partnerList = convertOssNickName3rd(partnerList);
		
		// Identification > 3rd Party Tab Insert
		int componentCount = 0;
		for (OssComponents bean : partnerList) {
			bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
			bean.setReferenceId(project.getPrjId());
			bean.setRefPartnerId(project.getRefPartnerId());
			
			projectMapper.insertOssComponentsCopy(bean);
			projectMapper.insertOssComponentsLicenseCopy(bean);
			componentCount++;
		}
		
		PartnerMaster partnerBean = new PartnerMaster();
		partnerBean.setPrjId(project.getPrjId());
		partnerBean.setPartnerId(project.getRefPartnerId());
		partnerBean.setComponentCount(String.valueOf(componentCount));
		
		// project - partner Map Insert
		partnerMapper.insertPartnerMapList(partnerBean);
	}

	@Override
	public void insertCopyConfirmStatusBomList(Project project, ProjectIdentification identification) {
		List<ProjectIdentification> bomList = projectMapper.selectBomList(identification);
		Comparator<ProjectIdentification> compare = Comparator
				.comparing(ProjectIdentification::getLicenseTypeIdx)
				.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(ProjectIdentification::getOssVersion, (str1, str2) -> str2.compareTo(str1))
				.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
				.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder())
				.thenComparing(ProjectIdentification::getMergeOrder);
		bomList.sort(compare);
		
		Map<String, List<OssComponentsLicense>> bomLicenseMap = new HashMap<>();
		List<OssComponentsLicense> bomLicenseList = projectMapper.selectBomLicenseList(identification);
		for (OssComponentsLicense ocl : bomLicenseList) {
			String key = ocl.getComponentId();
			List<OssComponentsLicense> bomLicenses = null;
			if (bomLicenseMap.containsKey(key)) {
				bomLicenses = bomLicenseMap.get(ocl.getComponentId());
			} else {
				bomLicenses = new ArrayList<>();
			}
			bomLicenses.add(ocl);
			bomLicenseMap.put(key, bomLicenses);
		}
		
		Project param = new Project();
		param.setReferenceId(identification.getReferenceId());
		param.setReferenceDiv(identification.getReferenceDiv());
		int ossComponentIdx = projectMapper.selectOssComponentMaxIdx(param);
		
		for (ProjectIdentification pi : bomList) {
			List<OssComponentsLicense> licenseList = null;
			pi.setReferenceId(project.getPrjId());
			
			if (bomLicenseMap.containsKey(pi.getComponentId())) {
				licenseList = bomLicenseMap.get(pi.getComponentId());
			}
			
			// 컴포넌트 마스터 인서트
			pi.setComponentIdx(Integer.toString(ossComponentIdx++));
			projectMapper.registBomComponents(pi);
			
			if (licenseList != null) {
				for (OssComponentsLicense licenseBean : licenseList) {
					licenseBean.setComponentId(pi.getComponentId());
					projectMapper.registComponentLicense(licenseBean);
				}
			}
			
		}
	}

	@Override
	public List<String> getPackageFileList(Project project, String filePath) {
		Project prj = getProjectBasicInfo(project.getCopyPrjId());
		List<String> fileSeqs = new ArrayList<>();
		
		if (!isEmpty(prj.getPackageFileId())) {
			List<UploadFile> uploadFile = fileService.setReusePackagingFile(prj.getPackageFileId());
			
			HashMap<String, Object> fileMap = new HashMap<>();
			fileMap.put("prjId", project.getPrjId());
			fileMap.put("refPrjId", project.getCopyPrjId());
			fileMap.put("refFileSeq", prj.getPackageFileId());
			fileMap.put("fileSeq", uploadFile.get(0).getRegistSeq());
			boolean reuseCheck = verificationService.setReusePackagingFile(fileMap);
			
			if (reuseCheck) {
				fileSeqs.add(uploadFile.get(0).getRegistSeq());
			}
			
			if (!isEmpty(prj.getPackageFileId2())) {
				List<UploadFile> file2 = fileService.setReusePackagingFile(prj.getPackageFileId2());
				fileMap.put("refFileSeq", prj.getPackageFileId2());
				fileMap.put("fileSeq", file2.get(0).getRegistSeq());
				reuseCheck = verificationService.setReusePackagingFile(fileMap);
				
				if (reuseCheck) {
					fileSeqs.add(file2.get(0).getRegistSeq());
				}
			}
			
			if (!isEmpty(prj.getPackageFileId3())) {
				List<UploadFile> file3 = fileService.setReusePackagingFile(prj.getPackageFileId3());
				fileMap.put("refFileSeq", prj.getPackageFileId3());
				fileMap.put("fileSeq", file3.get(0).getRegistSeq());
				reuseCheck = verificationService.setReusePackagingFile(fileMap);
				
				if (reuseCheck) {
					fileSeqs.add(file3.get(0).getRegistSeq());
				}
			}
			
			if (!isEmpty(prj.getPackageFileId4())) {
				List<UploadFile> file4 = fileService.setReusePackagingFile(prj.getPackageFileId4());
				fileMap.put("refFileSeq", prj.getPackageFileId4());
				fileMap.put("fileSeq", file4.get(0).getRegistSeq());
				reuseCheck = verificationService.setReusePackagingFile(fileMap);
				
				if (reuseCheck) {
					fileSeqs.add(file4.get(0).getRegistSeq());
				}
			}
			
			if (!isEmpty(prj.getPackageFileId5())) {
				List<UploadFile> file5 = fileService.setReusePackagingFile(prj.getPackageFileId5());
				fileMap.put("refFileSeq", prj.getPackageFileId5());
				fileMap.put("fileSeq", file5.get(0).getRegistSeq());
				reuseCheck = verificationService.setReusePackagingFile(fileMap);
				
				if (reuseCheck) {
					fileSeqs.add(file5.get(0).getRegistSeq());
				}
			}
		}
		
		return fileSeqs;
	}

	@Override
	public List<ProjectIdentification> selectIdentificationGridList(ProjectIdentification identification) {
		List<ProjectIdentification> list = projectMapper.selectIdentificationGridList(identification);
		list.sort(Comparator.comparing(ProjectIdentification::getComponentId));
		
		return list;
	}

	@Override
	public void updateCopyConfirmStatusProjectStatus(Project project) {
		projectMapper.updateCopyConfirmStatusProjectStatus(project);
	}

	@Override
	public void copySrcAndroidNoticeFile(Project project) {
		Project prj = getProjectBasicInfo(project.getCopyPrjId());
		
		if (!isEmpty(prj.getSrcAndroidNoticeFileId())) {
			String fileId = fileService.copyPhysicalFile(prj.getSrcAndroidNoticeFileId(), null, true);
			if (!isEmpty(fileId)) {
				project.setSrcAndroidNoticeFileId(fileId);
				projectMapper.updateFileId(project);
			}
		}
	}

	@Override
	public Map<String, List<Project>> updateProjectDivision(Project project) {
		Map<String, List<Project>> updateProjectDivMap = new HashMap<>();
		List<Project> beforeBeanList = new ArrayList<>();
		List<Project> afterBeanList = new ArrayList<>();
		
		Project param = new Project();
		String division = project.getPrjDivision();
		String comment = "";
		
		for (String prjId : project.getPrjIds()) {
			param.setPrjId(prjId);
			Project beforeBean = getProjectDetail(param);
			
			if (!avoidNull(beforeBean.getDivision(), "").equals(division)) {
				Project afterBean = getProjectDetail(param);
				afterBean.setDivision(division);
				
				projectMapper.updateProjectDivision(afterBean);
				
				comment = CommonFunction.getDiffItemComment(beforeBean, afterBean);
				
				afterBean.setUserComment(comment);
				
				Map<String, List<Project>> modelMap = getModelList(prjId);
				beforeBean.setModelList((List<Project>) modelMap.get("currentModelList"));
				afterBean.setModelList((List<Project>) modelMap.get("currentModelList"));
				
				if (afterBean.getWatcherList() != null && !afterBean.getWatcherList().isEmpty()) {
					List<String> prjWatchers = afterBean.getWatcherList().stream().map(e -> e.getPrjDivision() + "/" + e.getPrjUserId()).collect(Collectors.toList());
					afterBean.setWatchers(prjWatchers.toArray(new String[prjWatchers.size()]));
				}
				
				beforeBeanList.add(beforeBean);
				afterBeanList.add(afterBean);
			}
		}
		
		if (!beforeBeanList.isEmpty()) {
			updateProjectDivMap.put("before", beforeBeanList);
		}
		
		if (!afterBeanList.isEmpty()) {
			updateProjectDivMap.put("after", afterBeanList);
		}
		
		return updateProjectDivMap;
	}

	@Override
	public void updateComment(Project project) {
		projectMapper.updateComment(project);
	}

	@Override
	public String checkOssNicknameList(ProjectIdentification identification) {
		String referenceDivString = "";
		List<ProjectIdentification> bomList = projectMapper.selectBomList(identification);
		Comparator<ProjectIdentification> compare = Comparator
				.comparing(ProjectIdentification::getLicenseTypeIdx)
				.thenComparing(ProjectIdentification::getOssName, Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(ProjectIdentification::getOssVersion, (str1, str2) -> str2.compareTo(str1))
				.thenComparing(ProjectIdentification::getDownloadLocation, Comparator.reverseOrder())
				.thenComparing(ProjectIdentification::getLicenseName, Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(ProjectIdentification::getHomepage, Comparator.naturalOrder())
				.thenComparing(ProjectIdentification::getMergeOrder);
		bomList.sort(compare);
		
		if (bomList != null) {
			List<ProjectIdentification> checkList = bomList.stream()
																.filter(obj -> {
																	String ossName = (avoidNull(obj.getOssName())).toUpperCase();
																	String compareOssName = (avoidNull(CoCodeManager.OSS_INFO_UPPER_NAMES.get(obj.getOssName().toUpperCase()))).toUpperCase();
																	String referenceDiv = obj.getReferenceDiv();
																	return CoConstDef.FLAG_NO.equals(obj.getAdminCheckYn()) && !isEmpty(compareOssName) && !ossName.equals(compareOssName) && !CoConstDef.CD_DTL_COMPONENT_ID_DEP.equals(referenceDiv);
																}).collect(Collectors.toList());
			
			if (checkList.size() > 0) {
				for (ProjectIdentification row : checkList) {
					if (CoCodeManager.OSS_INFO_UPPER_NAMES.containsKey(row.getOssName().toUpperCase())) {
						switch(row.getReferenceDiv()) {
						case CoConstDef.CD_DTL_COMPONENT_ID_PARTNER : 
							if (!referenceDivString.contains("3rd")) {
								referenceDivString += "3rd" + ","; 
							}
							break;
						case CoConstDef.CD_DTL_COMPONENT_ID_SRC : 
							if (!referenceDivString.contains("SRC")) {
								referenceDivString += "SRC" + ","; 
							}
							break;
						case CoConstDef.CD_DTL_COMPONENT_ID_BIN : 
							if (!referenceDivString.contains("BIN")) {
								referenceDivString += "BIN" + ","; 
							}
							break;
						case CoConstDef.CD_DTL_COMPONENT_ID_ANDROID : 
							if (!referenceDivString.contains("ANDROID")) {
								referenceDivString += "ANDROID" + ","; 
							}
							break;
						}
					}
				}
				
				referenceDivString = referenceDivString.substring(0, referenceDivString.length()-1);
				return getMessage("msg.project.error.bom.usenickname", new String[]{referenceDivString});
			}
		}
		
		return null;
	}

	@Override
	public void deleteUploadFile(Project project) {
		Project prjInfo = projectMapper.getProjectBasicInfo(project);
		boolean fileDeleteCheckFlag = false;
		String physicalFilePath = "";
		T2File fileInfo = null;
		
		if (project.getReferenceDiv().equals(CoConstDef.CD_DTL_COMPONENT_ID_DEP) || project.getReferenceDiv().equals(CoConstDef.CD_DTL_COMPONENT_ID_SRC) 
				|| project.getReferenceDiv().equals(CoConstDef.CD_DTL_COMPONENT_ID_BIN) || project.getReferenceDiv().equals(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID)) {
			physicalFilePath = "Identification";
		}
		
		if (project.getCsvFile() != null) {
			for (int i = 0; i < project.getCsvFile().size(); i++) {
				if (i == 0) {
					fileInfo = fileService.selectFileInfo(project.getCsvFile().get(i).getFileSeq());
				}
				projectMapper.updateDeleteYNByFileSeq(project.getCsvFile().get(i));
				projectMapper.deleteFileBySeq(project.getCsvFile().get(i));
				fileService.deletePhysicalFile(project.getCsvFile().get(i), physicalFilePath);
			}
		}
		
		if (fileInfo != null) {
			T2File fileInfo2 = fileService.selectFileInfoById(fileInfo.getFileId());
			switch (project.getReferenceDiv()) {
			case CoConstDef.CD_DTL_COMPONENT_ID_DEP: 
				if (fileInfo2 == null && prjInfo.getDepCsvFileId() != null) {
					if (prjInfo.getDepCsvFileId().equals(fileInfo.getFileId())) {
						project.setDepCsvFileFlag(CoConstDef.FLAG_YES);
						fileDeleteCheckFlag = true;
					}
				}
				break;
			case CoConstDef.CD_DTL_COMPONENT_ID_SRC: 
				if (fileInfo2 == null && prjInfo.getSrcCsvFileId() != null) {
					if (prjInfo.getSrcCsvFileId().equals(fileInfo.getFileId())) {
						project.setSrcCsvFileFlag(CoConstDef.FLAG_YES);
						fileDeleteCheckFlag = true;
					}
				}
				break;
			case CoConstDef.CD_DTL_COMPONENT_ID_BIN: 
				if (fileInfo2 == null && prjInfo.getBinCsvFileId() != null) {
					if (prjInfo.getBinCsvFileId().equals(fileInfo.getFileId())) {
						project.setBinCsvFileFlag(CoConstDef.FLAG_YES);
						fileDeleteCheckFlag = true;
					}
				}
				
				if (fileInfo2 == null && prjInfo.getBinBinaryFileId() != null) {
					if (prjInfo.getBinBinaryFileId().equals(fileInfo.getFileId())) {
						project.setBinBinaryFileFlag(CoConstDef.FLAG_YES);
						fileDeleteCheckFlag = true;
					}
				}
				break;
			case CoConstDef.CD_DTL_COMPONENT_ID_ANDROID: 
				if (fileInfo2 == null && prjInfo.getSrcAndroidCsvFileId() != null) {
					if (prjInfo.getSrcAndroidCsvFileId().equals(fileInfo.getFileId())) {
						project.setSrcAndroidCsvFileFlag(CoConstDef.FLAG_YES);
						fileDeleteCheckFlag = true;
					}
				}
				break;
			default :
				break;
			}
		}
		
		if (fileDeleteCheckFlag) {
			projectMapper.updateFileId2(project);
		}
	}
	
	@Override
	public Map<String, Object> getSecurityGridList(Project project) {
		return getSecurityGridList(project, false);
	}
	
	@Override
	public Map<String, Object> getSecurityGridList(Project project, boolean isResolveDataEnabled) {
		Map<String, Object> rtnMap = new HashMap<>();
		List<OssComponents> totalList = new ArrayList<>();
		List<OssComponents> fullDiscoveredList = new ArrayList<>();
		Map<String, Object> securityGridMap = new HashMap<>();
		
		Set<String> deduplicatedkey = new LinkedHashSet<>();
	    Set<String> caseWithoutVersionKey = new LinkedHashSet<>();
	    Set<String> checkOssNameList = new LinkedHashSet<>();
		
		List<String> checkVulnScore = new ArrayList<>();
		Map<String, Object> vulnScore = new LinkedHashMap<>();
		vulnScore.put("Critical", 0);
		vulnScore.put("High", 0);
		vulnScore.put("Medium", 0);
		vulnScore.put("Low", 0);
		vulnScore.put("?", 0);
		
		Map<String, Object> vulnScoreResolution = new LinkedHashMap<>();
		vulnScoreResolution.put("Unresolved", 0);
		vulnScoreResolution.put("Fixed", 0);
		Map<String, Map<String, Object>> vulnScoreByOssVersion = new HashMap<>();

	    OssComponents oc = null;

	    ProjectIdentification identification = new ProjectIdentification();
	    identification.setReferenceId(project.getPrjId());

	    if (!isEmpty(project.getOssName())) {
	        identification.setOssName(project.getOssName());
	    }

	    identification.setOssVersion(avoidNull(project.getOssVersion()));

	    Project prjInfo = projectMapper.selectProjectMaster2(project.getPrjId());
	    if (!prjInfo.getNoticeType().equals(CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED)) {
	        identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
	    } else {
	        identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
	    }

	    identification.setSkipVulnerabilityResolution(CoConstDef.FLAG_YES);
	    List<Vulnerability> fullList = projectMapper.selectSecurityListForProject(identification);
	    
	    List<OssComponents> securityDatalist = projectMapper.getSecurityDataList(identification);
	    if (CollectionUtils.isNotEmpty(securityDatalist)) {
	        for (OssComponents oss : securityDatalist) {
	            String ossVersionVal = oss.getOssVersion();
	            String key;
	            if (!isEmpty(ossVersionVal)) {
	                key = (oss.getOssName() + "_" + ossVersionVal + "_" + oss.getCveId() + "_" + oss.getCvssScore()).toUpperCase();
	            } else {
	                key = (oss.getOssName() + "_" + avoidNull(ossVersionVal) + "_" + oss.getCvssScore()).toUpperCase();
	            }
	            securityGridMap.put(key, oss);
	        }
	    }

	    int gridIdx = 1;
	    if (CollectionUtils.isNotEmpty(fullList)) {
	        Map<String, List<Map<String, Object>>> cpeInfoMap = new HashMap<>();
	        Map<String, String> patchLinkMap = new HashMap<>();
	        Map<String, Set<String>> runningOnWithMap = new HashMap<>();
	        Map<String, Set<String>> versionsForCpeNames = new HashMap<>();

	        List<Map<String, Object>> cpeInfoList = projectMapper.getCpeInfoAndRangeForProject(identification);
	        if (CollectionUtils.isNotEmpty(cpeInfoList)) {
	        	Set<String> matchCriteriaIdSet = new HashSet<>();
	            for (Map<String, Object> cpeInfo : cpeInfoList) {
	                Object matchCriteriaId = cpeInfo.get("matchCriteriaId");
	                if (matchCriteriaId != null) {
	                    matchCriteriaIdSet.add(matchCriteriaId.toString());
	                }
	            }

	            if (!matchCriteriaIdSet.isEmpty()) {
	                List<String> matchCriteriaIds = new ArrayList<>(matchCriteriaIdSet);
	                int chunkSize = 500;

	                for (int i = 0; i < matchCriteriaIds.size(); i += chunkSize) {
	                    List<String> chunkedIds = matchCriteriaIds.subList(i, Math.min(i + chunkSize, matchCriteriaIds.size()));
	                    List<Map<String, Object>> versionsForMatchCriteriaIds = projectMapper.selectVersionsForCpeNames(chunkedIds);

	                    for (Map<String, Object> versionsMap : versionsForMatchCriteriaIds) {
	                        Object matchCriteriaIdObj = versionsMap.get("matchCriteriaId");
	                        Object versionObj = versionsMap.get("version");
	                        if (matchCriteriaIdObj == null || versionObj == null) {
	                            continue;
	                        }

	                        String matchCriteriaId = matchCriteriaIdObj.toString();
	                        String versionStr = versionObj.toString();

	                        Set<String> versionSet = new HashSet<>(Arrays.asList(versionStr.split(",")));
	                        versionsForCpeNames.put(matchCriteriaId, versionSet);
	                    }
	                }
	            }
	        }

	        for (Map<String, Object> cpeInfo : cpeInfoList) {
	            String cveId = (String) cpeInfo.get("cveId");
	            String product = (String) cpeInfo.get("product");

	            if (cveId == null || product == null) {
	                continue;
	            }

	            String key = (cveId + "_" + product).toUpperCase();
	            String key2 = cveId;
	            String patchLink = (String) cpeInfo.getOrDefault("patchLink", "");
	            String runningOnWith = (String) cpeInfo.getOrDefault("runningOnWith", "");
	            Object cntObj = cpeInfo.get("cpeInfoCnt");

	            int cpeInfoCnt = (cntObj != null) ? Integer.parseInt(cntObj.toString()) : 0;
	            if (cpeInfoCnt <= 0) {
	                continue;
	            }

	            cpeInfoMap.computeIfAbsent(key, k -> new ArrayList<>()).add(cpeInfo);

	            if (!isEmpty(patchLink)) {
	                patchLinkMap.putIfAbsent(key2, patchLink);
	            }

	            if (!isEmpty(runningOnWith)) {
	                Set<String> runningSet = runningOnWithMap.computeIfAbsent(key, k -> new LinkedHashSet<>());
	                String[] runningValues = runningOnWith.split("@");
	                Collections.addAll(runningSet, runningValues);
	            }
	        }

	        Map<String, String> runningOnWithStringMap = new HashMap<>();
	        if (!runningOnWithMap.isEmpty()) {
	            for (Map.Entry<String, Set<String>> entry : runningOnWithMap.entrySet()) {
	                Set<String> runningSet = entry.getValue();
	                if (!runningSet.isEmpty()) {
	                    runningOnWithStringMap.put(entry.getKey(), String.join(",", runningSet));
	                }
	            }
	        }

	        String serverDomain = CommonFunction.getProperty("server.domain");
	        StringBuilder sbKey = new StringBuilder();
	        StringBuilder sbKey2 = new StringBuilder();
	        StringBuilder sbKey3 = new StringBuilder();
	        StringBuilder sbCriteria = new StringBuilder();
	        StringBuilder sbVerRange = new StringBuilder();
	        StringBuilder sbRunning = new StringBuilder();

	        for (Vulnerability pi : fullList) {
	            boolean activateFlag = false;

	            String ossName = pi.getOssName();
	            String ossVersion = pi.getOssVersion();
	            String cveId = pi.getCveId();
	            String cvssScore = pi.getCvssScore();

	            if (isEmpty(ossVersion)) {
	                activateFlag = true;
	                sbKey3.setLength(0);
	                String keyWithoutVersion = sbKey3.append(ossName).append("_").append(ossVersion).toString().toUpperCase();
	                if (!caseWithoutVersionKey.add(keyWithoutVersion)) {
	                    continue;
	                }
	            }

	            sbKey.setLength(0);
	            
	            String key = sbKey.append(ossName).append("_").append(ossVersion).append("_").append(cveId).append("_").append(cvssScore).toString().toUpperCase();

	            if (!deduplicatedkey.add(key)) {
	                continue;
	            }

	            sbKey2.setLength(0);

	            String ossNameClean = (!isEmpty(ossName)) ? ossName.replace(' ', '_') : "";
	            String key2 = sbKey2.append(cveId).append("_").append(ossNameClean).toString().toUpperCase();
	            OssComponents bean = null;
	            
	            if (activateFlag) {
	                sbKey3.setLength(0);
	                String key3 = sbKey3.append(ossName).append("_").append(avoidNull(ossVersion)).append("_").append(cvssScore).toString().toUpperCase();
	                bean = (OssComponents) securityGridMap.get(key3);
	            } else {
	            	bean = (OssComponents) securityGridMap.get(key);
	            }

	            String vulnerabilityLink;
	            if (activateFlag) {
	                checkOssNameList.add(ossName);
	                vulnerabilityLink = serverDomain + "/vulnerability/vulnpopup?ossName=" + ossName + "&ossVersion=" + ossVersion;
	            } else {
	                vulnerabilityLink = "https://nvd.nist.gov/vuln/detail/" + cveId;
	            }

	            oc = new OssComponents();
	            oc.setGridId("jqg_sec_" + project.getPrjId() + "_" + gridIdx);
	            oc.setOssName(ossName);
	            oc.setOssVersion(ossVersion);
	            oc.setCvssScore(cvssScore);

	            if (!activateFlag) {
	                oc.setCveId(cveId);
	                oc.setPublDate(pi.getPublDate());
	            }

	            oc.setModiDate(pi.getModiDate());
	            oc.setVulnSummary(pi.getVulnSummary());

	            oc.setActivateFlag(activateFlag ? CoConstDef.FLAG_YES : CoConstDef.FLAG_NO);

	            oc.setVulnerabilityLink(vulnerabilityLink);
	            oc.setGroupKeyId(cveId);
	            oc.setSource("NVD");

	            if (!activateFlag) {
	                List<Map<String, Object>> matchCpeInfoList = cpeInfoMap.get(key2);
	                if (matchCpeInfoList != null) {
	                    sbCriteria.setLength(0);
	                    sbVerRange.setLength(0);

	                    String checkUrl = "";
	                    boolean emptyFlag = false;

	                    Set<String> criteriaSet = new LinkedHashSet<>();
	                    for (Map<String, Object> cpeInfo : matchCpeInfoList) {
	                        Object criteriaObj = cpeInfo.get("criteria");
	                        if (criteriaObj != null) {
	                            String cpeInfoCriteria = criteriaObj.toString();
	                            int firstIdx = cpeInfoCriteria.indexOf(':');
	                            int secondIdx = cpeInfoCriteria.indexOf(':', firstIdx + 1);
	                            int thirdIdx = cpeInfoCriteria.indexOf(':', secondIdx + 1);
	                            int fourthIdx = cpeInfoCriteria.indexOf(':', thirdIdx + 1);
	                            int fifthIdx = cpeInfoCriteria.indexOf(':', fourthIdx + 1);
	                            if (fifthIdx != -1) {
	                                int nextColonIdx = cpeInfoCriteria.indexOf(':', fifthIdx + 1);
	                                String versionPart = cpeInfoCriteria.substring(fifthIdx + 1, nextColonIdx == -1 ? cpeInfoCriteria.length() : nextColonIdx);

	                                if (!emptyFlag) {
	                                    checkUrl = cpeInfoCriteria;
	                                }

	                                if ((versionPart.equals("*") || versionPart.equals(ossVersion)) && criteriaSet.add(cpeInfoCriteria)) {
	                                    sbCriteria.append(cpeInfoCriteria).append(",");
	                                }
	                            }
	                        }

	                        boolean isFirstInRange = true;

	                        Object verStartInc = cpeInfo.get("verStartInc");
	                        if (verStartInc != null) {
	                            sbVerRange.append(isFirstInRange? "#" : "").append("From (including) : ").append(verStartInc).append("|");
	                            isFirstInRange = false;
	                        }

	                        Object verEndInc = cpeInfo.get("verEndInc");
	                        if (verEndInc != null) {
	                            sbVerRange.append(isFirstInRange ? "#" : "").append("Up to (including) : ").append(verEndInc).append("|");
	                            isFirstInRange = false;
	                        }

	                        Object verStartExc = cpeInfo.get("verStartExc");
	                        if (verStartExc != null) {
	                            sbVerRange.append(isFirstInRange ? "#" : "").append("From (excluding) : ").append(verStartExc).append("|");
	                            isFirstInRange = false;
	                        }

	                        Object verEndExc = cpeInfo.get("verEndExc");
	                        if (verEndExc != null) {
	                            sbVerRange.append(isFirstInRange ? "#" : "").append("Up to (excluding) : ").append(verEndExc).append("|");
	                            isFirstInRange = false;
	                        }

	                        emptyFlag = true;
	                    }

	                    if (sbCriteria.length() > 0) {
	                        oc.setCpeName(sbCriteria.substring(0, sbCriteria.length() - 1));
	                    } else if (!isEmpty(checkUrl)) {
	                        int firstColon = checkUrl.indexOf(':');
	                        int secondColon = checkUrl.indexOf(':', firstColon + 1);
	                        int thirdColon = checkUrl.indexOf(':', secondColon + 1);
	                        int fourthColon = checkUrl.indexOf(':', thirdColon + 1);
	                        int fifthColon = checkUrl.indexOf(':', fourthColon + 1);
	                        if (fifthColon != -1) {
	                            oc.setCpeName(checkUrl.substring(0, fifthColon) + ":*");
	                        } else {
	                            oc.setCpeName(checkUrl);
	                        }
	                    }

	                    String runningOnWithStr = "";
	                    String runningOnWith = runningOnWithStringMap.get(key2);
	                    if (!isEmpty(runningOnWith)) {
	                        sbRunning.setLength(0);
	                        Set<String> deduplicateKey = new HashSet<>();
	                        String[] rows = runningOnWith.split(",");
	                        
	                        for (String row : rows) {
	                            int pipeIdx = row.indexOf('|');
	                            if (pipeIdx == -1) {
	                                continue;
	                            }

	                            String rowStr = row.substring(0, pipeIdx);
	                            String matchCriteriaId = row.substring(pipeIdx + 1);

	                            Set<String> cpeNameInfos = versionsForCpeNames.get(matchCriteriaId);
	                            if (cpeNameInfos != null && cpeNameInfos.contains(ossVersion) && deduplicateKey.add(rowStr)) {
	                                sbRunning.append(rowStr).append(",");
	                            }
	                        }

	                        if (sbRunning.length() > 0) {
	                            runningOnWithStr = sbRunning.substring(0, sbRunning.length() - 1);
	                        }
	                    }

	                    if (sbVerRange.length() > 0) {
	                        String verRangeFinal = sbVerRange.substring(0, sbVerRange.length() - 1);
	                        if (!isEmpty(runningOnWithStr)) {
	                            verRangeFinal += "|Running on/with " + runningOnWithStr;
	                        }
	                        oc.setVerStartEndRange(verRangeFinal);
	                    } else {
	                        String verRangeFinal = "N/A";
	                        if (!isEmpty(runningOnWithStr)) {
	                            verRangeFinal = "Running on/with " + runningOnWithStr;
	                        }
	                        oc.setVerStartEndRange(verRangeFinal);
	                    }
	                }

	                String patchLink = patchLinkMap.get(cveId);
	                if (!isEmpty(patchLink)) {
	                    oc.setOfficialPatchLink(patchLink);
	                    oc.setVulnerabilityResolution("Unresolved");
	                } else {
	                    oc.setOfficialPatchLink("N/A");
	                    oc.setVulnerabilityResolution("Deferred (Not Available)");
	                }

	                oc.setSecurityPatchLink("N/A");
	            } else {
	                oc.setVulnerabilityResolution("");
	            }

	            if (bean != null) {
	                oc.setSecurityComments(bean.getSecurityComments());
	                if (!activateFlag) {
	                    oc.setVulnerabilityResolution(bean.getVulnerabilityResolution());
	                    if (!isEmpty(bean.getSecurityPatchLink()) || ("Fixed".equals(oc.getVulnerabilityResolution()) && isEmpty(bean.getSecurityPatchLink()))) {
	                        oc.setSecurityPatchLink(bean.getSecurityPatchLink());
	                    }
	                }
	            }

	            if (!activateFlag && !isResolveDataEnabled) {
	                generateDataToDisplayOverView(oc, checkVulnScore, vulnScore, vulnScoreResolution, vulnScoreByOssVersion);
	            }

	            fullDiscoveredList.add(oc);
	            gridIdx++;
	        }

	        checkVulnScore.clear();
	        caseWithoutVersionKey.clear();
	        deduplicatedkey.clear();
	        versionsForCpeNames.clear();
	        fullList.clear();
	    }

	    List<OssComponents> osvVulnerabilityDataList = osvDataService.getSecurityVulnerabilityList(securityGridMap, identification, project.getPrjId(), gridIdx, true);
	    if (CollectionUtils.isNotEmpty(osvVulnerabilityDataList)) {
	        Set<String> existingKeys = new HashSet<>(fullDiscoveredList.size() + osvVulnerabilityDataList.size());
	        for (OssComponents item : fullDiscoveredList) {
	            existingKeys.add(generateKey(item.getOssName(), item.getOssVersion(), item.getCveId(), null));
	        }

	        for (OssComponents item : osvVulnerabilityDataList) {
	            item.setSource("OSV");

	            String itemOssVersion = item.getOssVersion();
	            if (isEmpty(itemOssVersion)) {
	                checkOssNameList.add(item.getOssName());
	            }

	            String uniqueKey = generateKey(item.getOssName(), itemOssVersion, item.getCveId(), null);
	            if (existingKeys.add(uniqueKey)) {
	                if (!isEmpty(itemOssVersion) && !isResolveDataEnabled) {
	                    generateDataToDisplayOverView(item, checkVulnScore, vulnScore, vulnScoreResolution, vulnScoreByOssVersion);
	                }

	                fullDiscoveredList.add(item);
	            }
	        }

	        fullDiscoveredList.sort(Comparator
	                        .comparing(OssComponents::getOssName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
	                        .thenComparing(OssComponents::getOssVersion, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
	                        .thenComparing(OssComponents::getGroupKeyId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
	                        .thenComparing(item -> {
	                            String cveId = item.getCveId();
	                            String groupKeyId = item.getGroupKeyId();
	                            return (!isEmpty(cveId) && !isEmpty(groupKeyId) && cveId.trim().equalsIgnoreCase(groupKeyId.trim())) ? 0 : 1;
	                        })
	                        .thenComparing(OssComponents::getCveId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
	        );

	        osvVulnerabilityDataList.clear();
	    }

	    if (!isResolveDataEnabled) {
	        if (CollectionUtils.isNotEmpty(fullDiscoveredList)) {
	            double thresholdScore = Double.parseDouble(CoCodeManager.getCodeExpString(CoConstDef.CD_SECURITY_VULNERABILITY_SCORE, CoConstDef.CD_SECURITY_VULNERABILITY_DETAIL_SCORE));
	            totalList = fullDiscoveredList.stream()
	                            .filter(oss -> {
	                                String scoreStr = oss.getCvssScore();
	                                if (scoreStr == null || scoreStr.isEmpty()) {
	                                    return false;
	                                }
	                                try {
	                                    return Double.parseDouble(scoreStr) >= thresholdScore;
	                                } catch (NumberFormatException e) {
	                                    return false;
	                                }
	                            })
	                            .collect(Collectors.toList());
	        }

	        if (CollectionUtils.isNotEmpty(checkOssNameList)) {
	            List<String> distinctOssNames = new ArrayList<>(checkOssNameList);
	            StringBuilder sbWarning = new StringBuilder(getMessage("msg.project.security.check.version"));
	            sbWarning.append("<br/><br/>- ");

	            int size = distinctOssNames.size();
	            for (int i = 0; i < size; i++) {
	                String key = distinctOssNames.get(i);
	                sbWarning.append("<span style=\"cursor: pointer; color: blue;\" onclick=\"overview.vulnDetailPopup('")
	                        .append(key)
	                        .append("', '', '', 1);\">")
	                        .append(key)
	                        .append("</span>");
	                if (i < size - 1) {
	                    sbWarning.append(", ");
	                }
	            }

	            rtnMap.put("msg", sbWarning.toString());
	        }

	        Map<String, Object> overViewData = new HashMap<>();
	        overViewData.put("vulnScore", vulnScore);
	        overViewData.put("vulnScoreResolution", vulnScoreResolution);
	        overViewData.put("vulnScoreByOssVersion", vulnScoreByOssVersion);

	        rtnMap.put("totalList", totalList);
	        rtnMap.put("overviewData", overViewData);
	    }

		rtnMap.put("fullDiscoveredList", fullDiscoveredList);
		return rtnMap;
	}

	private String generateKey(String ossName, String ossVersion, String cveId, String cvssScore) {
		return String.format("%s_%s_%s_%s", String.valueOf(ossName), String.valueOf(ossVersion), String.valueOf(cveId), String.valueOf(cvssScore));
	}
	
	private void generateDataToDisplayOverView(OssComponents oc, List<String> checkVulnScore, Map<String, Object> vulnScore, Map<String, Object> vulnScoreResolution, Map<String, Map<String, Object>> vulnScoreByOssVersion) {
		// Count graph by vulnerability score range for all CVE IDs
		String cveId = (oc.getOssName() + "_" + oc.getOssVersion() + "_" + oc.getCveId()).toUpperCase();
		String cvssScore = oc.getCvssScore();
		String vulnerabilityResolution = avoidNull(oc.getVulnerabilityResolution());
		boolean isFixed = !isEmpty(vulnerabilityResolution) && "Fixed".equalsIgnoreCase(vulnerabilityResolution);
		String scoreStr = "";
		
		if (!isFixed && !isEmpty(cvssScore)) {
			if (CommonFunction.isBigDecimal(cvssScore)) {
				BigDecimal score = new BigDecimal(cvssScore);
				if (score.compareTo(new BigDecimal("9.0")) >= 0) {
					scoreStr = "Critical";
				} else if (score.compareTo(new BigDecimal("7.0")) >= 0) {
					scoreStr = "High";
				} else if (score.compareTo(new BigDecimal("4.0")) >= 0) {
					scoreStr = "Medium";
				} else if (score.compareTo(new BigDecimal("0.0")) >= 0) {
					scoreStr = "Low";
				}
			} else {
				scoreStr = "?";
			}
			if (!isEmpty(scoreStr) && !checkVulnScore.contains(cveId)) {
				if (vulnScore.containsKey(scoreStr)) {
					int cnt = (int) vulnScore.get(scoreStr);
					cnt++;
					vulnScore.replace(scoreStr, cnt); 
				} else {
					vulnScore.put(scoreStr, 1);
				}
				checkVulnScore.add(cveId);
			}
		}
		
		// Vulnerability resolution graph
		if (!isEmpty(vulnerabilityResolution)) {
			if (vulnScoreResolution.containsKey(vulnerabilityResolution)) {
				int count = (int) vulnScoreResolution.get(vulnerabilityResolution);
				count++;
				vulnScoreResolution.replace(vulnerabilityResolution, count); 
			}
		}
		
		// Displays counts for vulnerability scores by OSS version
		String ossName = oc.getOssName();
		String ossVersion = oc.getOssVersion();
		String key = ossName + "_" + avoidNull(ossVersion, "N/A");
		if (!isEmpty(scoreStr)) {
			Map<String, Object> vulnScoreByOssVersionMap = null;
			if (!vulnScoreByOssVersion.containsKey(key)) {
				vulnScoreByOssVersionMap = new LinkedHashMap<>();
				vulnScoreByOssVersionMap.put("Critical", 0);
				vulnScoreByOssVersionMap.put("High", 0);
				vulnScoreByOssVersionMap.put("Medium", 0);
				vulnScoreByOssVersionMap.put("Low", 0);
				vulnScoreByOssVersionMap.put("?", 0);
				if (vulnScoreByOssVersionMap.containsKey(scoreStr)) {
					vulnScoreByOssVersionMap.replace(scoreStr, 1);
				}
			} else {
				vulnScoreByOssVersionMap = vulnScoreByOssVersion.get(key);
				if (vulnScoreByOssVersionMap.containsKey(scoreStr)) {
					int cnt = (int) vulnScoreByOssVersionMap.get(scoreStr);
					cnt++;
					vulnScoreByOssVersionMap.replace(scoreStr, cnt);
				}
			}
			vulnScoreByOssVersion.put(key, vulnScoreByOssVersionMap);
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	@Transactional
	public void registSecurity(Project project, String tabName, List<OssComponents> ossComponents) {
		Map<String, OssComponents> securityGridMap = new HashMap<>();
		List<OssComponents> deleteDataList = new ArrayList<>();
		
		String prjId = project.getPrjId();
		ProjectIdentification identification = new ProjectIdentification();
		identification.setReferenceId(prjId);
		identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
		identification.setMerge(CoConstDef.FLAG_NO);
		
		Map<String, Object> bomObj = getIdentificationGridList(identification);
		List<ProjectIdentification> bomList = (List<ProjectIdentification>) bomObj.get("rows");
		
		for (ProjectIdentification pi : bomList) {
			if (pi.getOssName().equals("-")) continue;
			List<OssComponents> securityDatalist = projectMapper.getSecurityDataList(pi);
			if (securityDatalist != null) {
				for (OssComponents oss : securityDatalist) {
					String ossVersion = avoidNull(oss.getOssVersion());
					if (ossVersion.equals("-")) {
						ossVersion = "";
					}
					oss.setOssVersion(ossVersion);
					String key = (oss.getOssName() + "_" + ossVersion + "_" + oss.getCveId()).toUpperCase();
					securityGridMap.put(key, oss);
				}
			}
		}
		
		for (OssComponents oc : ossComponents) {
			oc.setReferenceId(prjId);
			String ossVersion = avoidNull(oc.getOssVersion());
			if (!isEmpty(ossVersion) && ossVersion.equals("-")) {
				ossVersion = "";
			}
			oc.setOssVersion(ossVersion);
			String key = (oc.getOssName() + "_" + ossVersion + "_" + oc.getCveId()).toUpperCase();
			if (securityGridMap.containsKey(key)) {
				deleteDataList.add(oc);
			}
		}
		
		if (!deleteDataList.isEmpty() || (ossComponents != null && !ossComponents.isEmpty())) {
			try (SqlSession sqlSession = sqlSessionFactory.openSession(ExecutorType.BATCH)) {
				 ProjectMapper mapper = sqlSession.getMapper(ProjectMapper.class);
				 
				 int cnt = 0;
				 for (OssComponents bean : deleteDataList) {
					 mapper.deleteSecurityData(bean);
					 if (cnt++ == 1000) {
						 sqlSession.flushStatements();
						 cnt = 0;
					 }
				 }
				 
				 if (cnt > 0) sqlSession.flushStatements();
				 
				 cnt = 0;
				 for (OssComponents bean : ossComponents) {
					 mapper.insertSecurityData(bean);
					 if (cnt++ == 1000) {
						 sqlSession.flushStatements();
						 cnt = 0;
					 }
				 }
				 
				 if (cnt > 0) {
					 sqlSession.flushStatements();
				 }
				 
				 sqlSession.commit();
			}
		}
		
		if (!isEmpty(project.getScrtCsvFileId())) {
			projectMapper.updateFileId(project);
			
			if (project.getCsvFileSeq() != null) {
				for (int i = 0; i < project.getCsvFileSeq().size(); i++) {
					projectMapper.updateFileBySeq(project.getCsvFileSeq().get(i));
				}				
			}
		}
	}
	
	@Override
	public Map<String, Object> getExportDataForSBOMInfo(OssNotice ossNotice) {
		Map<String, Object> model = new HashMap<String, Object>();
		
		String prjName = "";
		String prjVersion = "";
		String prjId = "";
		String distributeSite = "";
		int dashSeq = 0;
		
		Project project = new Project();
		project.setPrjId(ossNotice.getPrjId());
		
		project = projectMapper.getProjectBasicInfo(project);
		
		if (project != null){
			if (isEmpty(prjName)) {
				prjName = project.getPrjName();
			}
			
			if (isEmpty(prjId)) {
				prjId = project.getPrjId();
			}
			
			if (isEmpty(prjVersion)) {
				prjVersion = project.getPrjVersion();
			}
			
			if (isEmpty(distributeSite)) {
				distributeSite = project.getDistributeTarget();
			}
		}
		
		ProjectIdentification identification = new ProjectIdentification();
		identification.setReferenceId(ossNotice.getPrjId());
		identification.setReferenceDiv(!CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(ossNotice.getRefDiv()) ? CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM : CoConstDef.CD_DTL_COMPONENT_ID_BOM);
		
		List<OssComponents> ossComponentList = projectMapper.selectOssComponentsSbomList(identification);
		
		// TYPE별 구분
		Map<String, OssComponents> noticeInfo = new HashMap<>();
		Map<String, OssComponents> srcInfo = new HashMap<>();
		Map<String, OssComponents> notObligationInfo = new HashMap<>();
		
		if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(identification.getReferenceDiv()) && CollectionUtils.isNotEmpty(ossComponentList)) {
			Map<String, OssComponents> ossComponentMap = new LinkedHashMap<>();
			OssComponents ossComponent;
			
			for (OssComponents bean : ossComponentList) {
				String componentKey = "";
				if (isEmpty(bean.getOssName()) || isEmpty(bean.getLicenseName())) {
					continue;
				}
				componentKey = (bean.getOssName() + "|" + bean.getOssVersion()).toUpperCase();
				if ("-".equals(bean.getOssName())) {
					componentKey += dashSeq++;
				}
				
				if (ossComponentMap.containsKey(componentKey)) {
					ossComponent = ossComponentMap.get(componentKey);
				} else {
					ossComponent = bean;
				}
				
				OssComponentsLicense license = new OssComponentsLicense();
				license.setLicenseId(bean.getLicenseId());
				license.setLicenseName(bean.getLicenseName());
				license.setLicenseText(bean.getLicenseText());
				license.setAttribution(bean.getAttribution());
				
				if (!checkLicenseDuplicated(ossComponent.getOssComponentsLicense(), license)) {
					ossComponent.addOssComponentsLicense(license);
					
					if (CoConstDef.FLAG_NO.equals(ossComponent.getAdminCheckYn())) {
						bean.setOssCopyright(findAddedOssCopyright(bean.getOssId(), bean.getLicenseId(), bean.getOssCopyright()));
						
						if (!isEmpty(bean.getOssCopyright())) {
							String addCopyright = avoidNull(ossComponent.getCopyrightText());
							
							if (!isEmpty(ossComponent.getCopyrightText())) {
								addCopyright += "\r\n";
							}
							 
							addCopyright += bean.getOssCopyright();
							ossComponent.setCopyrightText(addCopyright);
						}
					}
				}
				
				if (!isEmpty(bean.getPackageUrl()) && isEmpty(ossComponent.getPackageUrl())) {
					ossComponent.setPackageUrl(bean.getPackageUrl());
				}
				
				ossComponentMap.put(componentKey, ossComponent);
			}
			ossComponentList = ossComponentMap.values().stream().collect(Collectors.toList());
		}
		
		OssComponents ossComponent;
		for (OssComponents bean : ossComponentList) {
			String componentKey = "";
			if (isEmpty(bean.getOssName()) || isEmpty(bean.getLicenseName())) {
				continue;
			}
			componentKey = (bean.getOssName() + "|" + bean.getOssVersion()).toUpperCase();
			if ("-".equals(bean.getOssName())) {
				componentKey += dashSeq++;
			}
			if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(identification.getReferenceDiv()) && !isEmpty(bean.getPackageUrl())) {
				componentKey = bean.getPackageUrl().toUpperCase();
			}
			
			// type
			boolean isDisclosure = CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE.equals(bean.getObligationType()) || CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE_ONLY.equals(bean.getObligationType());
			boolean isNotice = CoConstDef.CD_DTL_OBLIGATION_NOTICE.equals(bean.getObligationType());
			
			if (CoConstDef.CD_DTL_NOTICE_TYPE_ACCOMPANIED.equals(ossNotice.getNoticeType())) {
				isDisclosure = true;
			}
			
			boolean addDisclosure = isDisclosure && srcInfo.containsKey(componentKey);
			boolean addNotice = !isDisclosure && noticeInfo.containsKey(componentKey);
			boolean addNotObligation = notObligationInfo.containsKey(componentKey);
			
			if (addDisclosure) {
				ossComponent = srcInfo.get(componentKey);
			} else if (addNotice) {
				ossComponent = noticeInfo.get(componentKey);
			} else if (addNotObligation) {
				ossComponent = notObligationInfo.get(componentKey);
			} else {
				ossComponent = bean;
			}
			
			// 라이선스 정보 생성
			OssComponentsLicense license = new OssComponentsLicense();
			license.setLicenseId(bean.getLicenseId());
			license.setLicenseName(bean.getLicenseName());
			license.setLicenseText(bean.getLicenseText());
			license.setAttribution(bean.getAttribution());
			
			// 하나의 oss에 대해서 동일한 LICENSE가 복수 표시되는 현상 
			// 일단 여기서 막는다. (쿼리가 잘못된 건지, DATA가 꼬이는건지 모르겠음)
			if (!checkLicenseDuplicated(ossComponent.getOssComponentsLicense(), license)) {
				ossComponent.addOssComponentsLicense(license);
				
				if (CoConstDef.FLAG_NO.equals(ossComponent.getAdminCheckYn())) {
					bean.setOssCopyright(findAddedOssCopyright(bean.getOssId(), bean.getLicenseId(), bean.getOssCopyright()));
					
					// multi license 추가 copyright
					if (!isEmpty(bean.getOssCopyright())) {
						String addCopyright = avoidNull(ossComponent.getCopyrightText());
						
						if (!isEmpty(ossComponent.getCopyrightText())) {
							addCopyright += "\r\n";
						}
						 
						addCopyright += bean.getOssCopyright();
						ossComponent.setCopyrightText(addCopyright);
					}
				}
			}
			
			if (isDisclosure) {
				if (addDisclosure) {
					srcInfo.replace(componentKey, ossComponent);
				} else {
					srcInfo.put(componentKey, ossComponent);
				}
			} else if (isNotice) {
				if (addNotice) {
					noticeInfo.replace(componentKey, ossComponent);
				} else {
					noticeInfo.put(componentKey, ossComponent);
				}
			} else {
				if (addNotObligation) {
					notObligationInfo.replace(componentKey, ossComponent);
				} else {
					notObligationInfo.put(componentKey, ossComponent);
				}
			}
		}
		
		List<OssComponents> addOssComponentList = projectMapper.selectOssComponentsListClassAppend(identification);
		
		if (addOssComponentList != null) {
			for (OssComponents bean : addOssComponentList) {
				String componentKey = "";
				if (isEmpty(bean.getLicenseName())) {
					continue;
				}
				componentKey = (bean.getOssName() + "|" + bean.getOssVersion()).toUpperCase();
				if ("-".equals(bean.getOssName())) {
					componentKey += dashSeq++;
				}
				if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(identification.getReferenceDiv()) && !isEmpty(bean.getPackageUrl())) {
					componentKey = bean.getPackageUrl().toUpperCase();
				}
				
				OssComponentsLicense license = new OssComponentsLicense();
				license.setLicenseId(bean.getLicenseId());
				license.setLicenseName(bean.getLicenseName());
				license.setLicenseText(bean.getLicenseText());
				license.setAttribution(bean.getAttribution());
				
				if (!checkLicenseDuplicated(bean.getOssComponentsLicense(), license)) {
					bean.addOssComponentsLicense(license);
				}
				
				boolean disclosureFlag = false;
				boolean noticeFlag = false;
				
				switch(CommonFunction.checkObligationSelectedLicense(bean.getOssComponentsLicense())){
					case CoConstDef.CD_DTL_OBLIGATION_DISCLOSURE: 
						srcInfo.put(componentKey, bean);
						disclosureFlag = true;
						break;
					case CoConstDef.CD_DTL_OBLIGATION_NOTICE: 
						noticeInfo.put(componentKey, bean);
						noticeFlag = true;
						break;
				}
				
				if (!disclosureFlag && !noticeFlag) {
					notObligationInfo.put(componentKey, bean);
				}
			}
		}
		
		boolean isTextNotice = "text".equals(ossNotice.getFileType());
		
		Map<String, String> ossAttributionMap = new HashMap<>();
		// 개행처리 및 velocity용 list 생성
		List<OssComponents> noticeList = new ArrayList<>();
		
		for (OssComponents bean : noticeInfo.values()) {
			if (isTextNotice) {
				bean.setCopyrightText(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getCopyrightText()))));
				bean.setLicenseText(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getLicenseText()))));
				bean.setOssAttribution(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getOssAttribution()))));
			} else {
				bean.setCopyrightText(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getCopyrightText()))));
				bean.setLicenseText(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getLicenseText()))));
				bean.setOssAttribution(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getOssAttribution()))));
			}
			if (!isEmpty(bean.getOssAttribution()) && !ossAttributionMap.containsKey(avoidNull(bean.getOssName()) + "_" + avoidNull(bean.getOssVersion()))) {
				ossAttributionMap.put(avoidNull(bean.getOssName()) + "_" + avoidNull(bean.getOssVersion()), avoidNull(bean.getOssName(), "") + "__" + bean.getOssAttribution());
			}
			if (!isEmpty(bean.getOssName())) {
				bean.setOssName(StringUtil.replaceHtmlEscape(bean.getOssName()));
			}
			if (isEmpty(bean.getPackageUrl())) {
				bean.setPackageUrl(CommonFunction.configurePackageUrl(bean));
			}
			
			noticeList.add(bean);
		}
		
		Collections.sort(noticeList, new Comparator<OssComponents>() {
			@Override
			public int compare(OssComponents oc1, OssComponents oc2) {
				return oc1.getOssName().toUpperCase().compareTo(oc2.getOssName().toUpperCase());
			}
		});
		
		List<OssComponents> srcList = new ArrayList<>();
		
		for (OssComponents bean : srcInfo.values()) {
			if (isTextNotice) {
				bean.setCopyrightText(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getCopyrightText()))));
				bean.setLicenseText(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getLicenseText()))));
				bean.setOssAttribution(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getOssAttribution()))));
			} else {
				bean.setCopyrightText(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getCopyrightText()))));
				bean.setLicenseText(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getLicenseText()))));
				bean.setOssAttribution(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getOssAttribution()))));
			}
			if (!isEmpty(bean.getOssAttribution()) && !ossAttributionMap.containsKey(avoidNull(bean.getOssName()) + "_" + avoidNull(bean.getOssVersion()))) {
				ossAttributionMap.put(avoidNull(bean.getOssName()) + "_" + avoidNull(bean.getOssVersion()), avoidNull(bean.getOssName(), "") + "__" + bean.getOssAttribution());
			}
			if (!isEmpty(bean.getOssName())) {
				bean.setOssName(StringUtil.replaceHtmlEscape(bean.getOssName()));
			}
			if (isEmpty(bean.getPackageUrl())) {
				bean.setPackageUrl(CommonFunction.configurePackageUrl(bean));
			}
			
			srcList.add(bean);
		}
		
		Collections.sort(srcList, new Comparator<OssComponents>() {
			@Override
			public int compare(OssComponents oc1, OssComponents oc2) {
				return oc1.getOssName().toUpperCase().compareTo(oc2.getOssName().toUpperCase());
			}
		});
		
		List<OssComponents> notObligationList = new ArrayList<>();
		
		for (OssComponents bean : notObligationInfo.values()) {
			if (isTextNotice) {
				bean.setCopyrightText(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getCopyrightText()))));
				bean.setLicenseText(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getLicenseText()))));
				bean.setOssAttribution(CommonFunction.lineReplaceToBR(StringEscapeUtils.unescapeHtml4(avoidNull(bean.getOssAttribution()))));
			} else {
				bean.setCopyrightText(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getCopyrightText()))));
				bean.setLicenseText(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getLicenseText()))));
				bean.setOssAttribution(CommonFunction.lineReplaceToBR(StringEscapeUtils.escapeHtml4(avoidNull(bean.getOssAttribution()))));
			}
			if (!isEmpty(bean.getOssAttribution()) && !ossAttributionMap.containsKey(avoidNull(bean.getOssName()) + "_" + avoidNull(bean.getOssVersion()))) {
				ossAttributionMap.put(avoidNull(bean.getOssName()) + "_" + avoidNull(bean.getOssVersion()), avoidNull(bean.getOssName(), "") + "__" + bean.getOssAttribution());
			}
			if (!isEmpty(bean.getOssName())) {
				bean.setOssName(StringUtil.replaceHtmlEscape(bean.getOssName()));
			}
			if (isEmpty(bean.getPackageUrl())) {
				bean.setPackageUrl(CommonFunction.configurePackageUrl(bean));
			}
			
			notObligationList.add(bean);
		}
		
		Collections.sort(notObligationList, new Comparator<OssComponents>() {
			@Override
			public int compare(OssComponents oc1, OssComponents oc2) {
				return oc1.getOssName().toUpperCase().compareTo(oc2.getOssName().toUpperCase());
			}
		});
		
		model.put("noticeObligationList", noticeList);
		model.put("disclosureObligationList", srcList);
		model.put("notObligationList", notObligationList);
		model.put("addOssComponentList", addOssComponentList);
		
		return model;
	}

	private boolean checkLicenseDuplicated(List<OssComponentsLicense> ossComponentsLicense, OssComponentsLicense license) {
		if (ossComponentsLicense != null) {
			if (!isEmpty(license.getLicenseId())) {
				for (OssComponentsLicense bean : ossComponentsLicense) {
					if (bean.getLicenseId().equals(license.getLicenseId())) {
						return true;
					}
				}
			} else if (isEmpty(license.getLicenseId()) && !isEmpty(license.getLicenseName())) {
				for (OssComponentsLicense bean : ossComponentsLicense) {
					if (bean.getLicenseName().equals(license.getLicenseName())) {
						return true;
					}
				}
			}
		}
		
		return false;
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public boolean checkReqEntrySecurity(Project project, String tabMenu) {
		boolean reqEntryFlag = false;
		Map<String, Object> result = getSecurityGridList(project);
		
		switch (tabMenu) {
		case "fixed" : 
			if (result.containsKey("fixedList")) {
				List<OssComponents> fixedList = (List<OssComponents>) result.get("fixedList");
				fixedList = fixedList.stream().filter(e -> e.getOssVersion().isEmpty()
															|| (e.getVulnerabilityResolution().equals("Fixed") && isEmpty(avoidNull(e.getSecurityPatchLink())))
															|| (!e.getVulnerabilityResolution().equals("Fixed") && !e.getVulnerabilityResolution().equals("Unresolved") && isEmpty(avoidNull(e.getSecurityComments())))
															|| e.getVulnerabilityResolution().equals("Unresolved")).collect(Collectors.toList());
				if (!fixedList.isEmpty()) {
					reqEntryFlag = true;
				}
			}
			break;
		case "notfixed" : 
			if (result.containsKey("notFixedList")) {
				List<OssComponents> notFixedList = (List<OssComponents>) result.get("notFixedList");
				notFixedList = notFixedList.stream().filter(e -> isEmpty(avoidNull(e.getOssVersion()))
															|| (e.getVulnerabilityResolution().equals("Fixed") && isEmpty(avoidNull(e.getSecurityPatchLink())))
															|| (!e.getVulnerabilityResolution().equals("Fixed") && !e.getVulnerabilityResolution().equals("Unresolved") && isEmpty(avoidNull(e.getSecurityComments())))
															|| e.getVulnerabilityResolution().equals("Unresolved")).collect(Collectors.toList());
				if (!notFixedList.isEmpty()) {
					reqEntryFlag = true;
				}
			}
			break;
		default : 
			if (result.containsKey("totalList")) {
				List<OssComponents> totalList = (List<OssComponents>) result.get("totalList");
				List<OssComponents> filteredTotalList = totalList.stream().filter(e -> e.getOssVersion().isEmpty()
															|| (e.getVulnerabilityResolution().equals("Fixed") && isEmpty(avoidNull(e.getSecurityPatchLink())))
															|| (!e.getVulnerabilityResolution().equals("Fixed") && !e.getVulnerabilityResolution().equals("Unresolved") && isEmpty(avoidNull(e.getSecurityComments())))
															|| e.getVulnerabilityResolution().equals("Unresolved")).collect(Collectors.toList());
				if (!filteredTotalList.isEmpty()) {
					reqEntryFlag = true;
				}
			}
			break;
		}
		
		return reqEntryFlag;
	}

	@Override
	public void copySecurityDataForProject(Project project, Project bean) {
		boolean copyFlag = projectMapper.copySecurityDataForProjectCnt(project) > 0 ? true : false;
		if (copyFlag) {
			projectMapper.copySecurityDataForProject(project);
		}
		
		project.setCvssScoreMax(bean.getCvssScoreMax());
		project.setVulnerabilityResolution(bean.getVulnerabilityResolution());
		projectMapper.updateProjectForSecurity(project);
	}
	
	@Override
	public Map<String, Object> checkSelectDownloadFile(Project project) {
		Map<String, Object> resMap = new HashMap<>();
		List<String> overMaxLengthOssList = new ArrayList<>();
		boolean emptyCheckFlag = false;
		
		if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(project.getReferenceDiv()) || CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM.equals(project.getReferenceDiv())) {
			List<ProjectIdentification> list = projectMapper.checkSelectDownloadFileForBOM(project);
			if (list != null) {
				for (ProjectIdentification bean : list) {
					if (!isEmpty(bean.getCopyright()) && bean.getCopyright().length() > 32767 && !isEmpty(bean.getOssName())) {
						String key = bean.getOssName() + " (" + avoidNull(bean.getOssVersion(), "N/A") + ")";
						if (!overMaxLengthOssList.contains(key)) {
							overMaxLengthOssList.add(key);
						}
					}
					if (!bean.getLicenseTypeIdx().equals("1") || (isEmpty(bean.getOssName()) && !isEmpty(bean.getLicenseName()) && CommonFunction.isIgnoreLicense(bean.getLicenseName()))) {
						continue;
					}
					if (isEmpty(bean.getOssName()) || (isEmpty(bean.getLicenseId()) && isEmpty(bean.getLicenseName()))) {
						emptyCheckFlag = true;
					}
				}
			}
		} else {
			List<OssComponents> list = projectMapper.checkSelectDownloadFile(project);
			if (list != null) {
				for (OssComponents oss : list) {
					if (!isEmpty(oss.getCopyrightText()) && oss.getCopyrightText().length() > 32767 && !isEmpty(oss.getOssName())) {
						String key = oss.getOssName() + " (" + avoidNull(oss.getOssVersion(), "N/A") + ")";
						if (!overMaxLengthOssList.contains(key)) {
							overMaxLengthOssList.add(key);
						}
					}
					if (isEmpty(oss.getOssName()) && !isEmpty(oss.getLicenseName()) && CommonFunction.isIgnoreLicense(oss.getLicenseName())) {
						continue;
					}
					if (isEmpty(oss.getOssName()) || (isEmpty(oss.getLicenseId()) && isEmpty(oss.getLicenseName()))) {
						emptyCheckFlag = true;
					}
				}
			}
		}
		
		if (emptyCheckFlag) {
			resMap.put("isValid", false);
		} else {
			resMap.put("isValid", true);
		}
		if (!overMaxLengthOssList.isEmpty()) {
			resMap.put("overMaxLengthOssList", overMaxLengthOssList);
		}
		
		return resMap;
	}

	@Override
	public List<OssComponents> getDependenciesDataList(Project project) {
		return projectMapper.getDependenciesDataList(project);
	}

	@Override
	public void setNoticeFileFormat(Project project, List<String> noticeFileFormatList) {
		if (noticeFileFormatList.contains("chkAllowDownloadNoticeHTML")) {
			project.setAllowDownloadNoticeHTMLYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadNoticeHTMLYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadNoticeText")) {
			project.setAllowDownloadNoticeTextYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadNoticeTextYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSimpleHTML")) {
			project.setAllowDownloadSimpleHTMLYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSimpleHTMLYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSimpleText")) {
			project.setAllowDownloadSimpleTextYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSimpleTextYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSPDXSheet")) {
			project.setAllowDownloadSPDXSheetYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSPDXSheetYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSPDXRdf")) {
			project.setAllowDownloadSPDXRdfYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSPDXRdfYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSPDXTag")) {
			project.setAllowDownloadSPDXTagYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSPDXTagYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSPDXJson")) {
			project.setAllowDownloadSPDXJsonYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSPDXJsonYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadSPDXYaml")) {
			project.setAllowDownloadSPDXYamlYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadSPDXYamlYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadCDXJson")) {
			project.setAllowDownloadCDXJsonYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadCDXJsonYn(CoConstDef.FLAG_NO);
		}
		if (noticeFileFormatList.contains("chkAllowDownloadCDXXml")) {
			project.setAllowDownloadCDXXmlYn(CoConstDef.FLAG_YES);
		} else {
			project.setAllowDownloadCDXXmlYn(CoConstDef.FLAG_NO);
		}
	}

	@Override
	public void updateSecurityDataForProject(String prjId) {
		// check project notice
		Project project = new Project();
		project.setPrjId(prjId);
		project.setStandardScore(Float.valueOf(CoCodeManager.getCodeExpString(CoConstDef.CD_VULNERABILITY_MAILING_SCORE, CoConstDef.CD_VULNERABILITY_MAILING_SCORE_STANDARD)));
		
		// set vulnerability resolution
		Project securityBean = checkIfVulnerabilityResolutionIsFixed(project);
		if (securityBean != null) {
			if (!CoConstDef.FLAG_NO.equals(securityBean.getSecCode())) {
				if (securityBean.getSecCode().equals("Fixed")) {
					securityBean.setVulnerabilityResolution("Resolved");
					if (CoConstDef.FLAG_NO.equals(securityBean.getCvssScore())) {
						securityBean.setCvssScoreMax("N/A");
					} else {
						securityBean.setCvssScoreMax(securityBean.getCvssScore());
					}
				} else {
					if (!securityBean.getCvssScore().equals("0") && !CoConstDef.FLAG_NO.equals(securityBean.getCvssScore())) {
						if (new BigDecimal(securityBean.getCvssScore()).compareTo(new BigDecimal(project.getStandardScore())) > 0) {
							securityBean.setVulnerabilityResolution("Need to resolve");
						} else {
							securityBean.setVulnerabilityResolution("Discovered");
						}
						securityBean.setCvssScoreMax(securityBean.getCvssScore());
					} else {
						securityBean.setVulnerabilityResolution("Discovered");
						securityBean.setCvssScoreMax("N/A");
					}
				}
			} else {
				securityBean.setVulnerabilityResolution("Discovered");
				if (!securityBean.getCvssScore().equals("0") && !CoConstDef.FLAG_NO.equals(securityBean.getCvssScore())) {
					securityBean.setCvssScoreMax(securityBean.getCvssScore());
				} else {
					securityBean.setCvssScoreMax("N/A");
				}
			}
			
			// update security data for project
			projectMapper.updateProjectForSecurity(securityBean);
		}
	}

	@Override
	public void updatePreparedStatement(List<ProjectIdentification> updateOssComponentList, List<ProjectIdentification> insertOssComponentList, List<OssComponentsLicense> insertOssComponentLicenseList, List<String> deleteRows) {
		Connection conn = null;
		PreparedStatement stmt = null;
		PreparedStatement stmt2 = null;
		PreparedStatement stmt3 = null;
		
		String query = "";
		
		try{
			Class.forName(JDBC_DRIVER);
			conn = DriverManager.getConnection(DB_URL,USERNAME,PASSWORD);
			conn.setAutoCommit(false);
			
			int idx = 1;
			if (updateOssComponentList != null && updateOssComponentList.size() > 0) {
				query = "UPDATE OSS_COMPONENTS SET OSS_ID = ?, OSS_NAME = TRIM(?), OSS_VERSION = TRIM(REPLACE(?, 'N/A','')), DOWNLOAD_LOCATION = ?, HOMEPAGE = ?, FILE_PATH = ?, EXCLUDE_YN = ?, BINARY_NAME = ?, BINARY_NOTICE = ?, CUSTOM_BINARY_YN = ?, COPYRIGHT = ?,"
						+ " OBLIGATION_TYPE = ?, COMMENTS = ?, DEPENDENCIES = ?, REF_OSS_NAME = ?, PACKAGE_URL = ?"
						+ " WHERE COMPONENT_ID = ?;";
				stmt = conn.prepareStatement(query);
				
				for (ProjectIdentification item : updateOssComponentList) {
					stmt.setString(1, item.getOssId());
					stmt.setString(2, item.getOssName());
					stmt.setString(3, item.getOssVersion());
					stmt.setString(4, item.getDownloadLocation());
					stmt.setString(5, item.getHomepage());
					stmt.setString(6, item.getFilePath());
					stmt.setString(7, item.getExcludeYn());
					stmt.setString(8, item.getBinaryName());
					stmt.setString(9, item.getBinaryNotice());
					stmt.setString(10, item.getCustomBinaryYn());
					stmt.setString(11, item.getCopyrightText());
					stmt.setString(12, isEmpty(item.getObligationType()) ? null : item.getObligationType());
					stmt.setString(13, item.getComments());
					stmt.setString(14, isEmpty(item.getDependencies()) ? null : item.getDependencies());
					stmt.setString(15, isEmpty(item.getRefOssName()) ? null : item.getRefOssName());
					stmt.setString(16, isEmpty(item.getPackageUrl()) ? null : item.getPackageUrl());
					stmt.setString(17, item.getComponentId());
					stmt.addBatch();
					stmt.clearParameters();
					
					if ((idx % 1000) == 0) {
						stmt.executeBatch();
						stmt.clearBatch();
			            conn.commit();
					}
					
					idx++;
				}

				stmt.executeBatch() ;
				conn.commit();
			}
			
			Map<String, String> componentIdMap = new HashMap<>();
			Map<String, String> gridMap = new HashMap<>();
			
			if (insertOssComponentList != null && insertOssComponentList.size() > 0) {
				query = "INSERT INTO OSS_COMPONENTS (REFERENCE_ID, REFERENCE_DIV, COMPONENT_IDX, OSS_ID, OSS_NAME, OSS_VERSION, DOWNLOAD_LOCATION, HOMEPAGE, FILE_PATH, EXCLUDE_YN, COPYRIGHT, BINARY_NAME, BINARY_SIZE, BINARY_NOTICE, CUSTOM_BINARY_YN, REF_PARTNER_ID"
						+ ", REF_PRJ_ID, REF_BAT_ID, REF_COMPONENT_ID, REPORT_FILE_ID, BAT_STRING_MATCH_PERCENTAGE, BAT_PERCENTAGE, BAT_SCORE, OBLIGATION_TYPE, COMMENTS, DEPENDENCIES, REF_OSS_NAME, TLSH, CHECK_SUM, PACKAGE_URL) "
						+ "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?);";
				stmt2 = conn.prepareStatement(query, PreparedStatement.RETURN_GENERATED_KEYS);
				
				idx = 1;
				int rsIdx = 1;
				
				for (ProjectIdentification item : insertOssComponentList) {
					stmt2.setString(1, item.getReferenceId());
					stmt2.setString(2, item.getReferenceDiv());
					stmt2.setString(3, item.getComponentIdx());
					stmt2.setString(4, isEmpty(item.getOssId()) ? null : item.getOssId());
					stmt2.setString(5, item.getOssName().trim());
					stmt2.setString(6, item.getOssVersion().equals("N/A") ? "" : item.getOssVersion().trim());
					stmt2.setString(7, item.getDownloadLocation());
					stmt2.setString(8, item.getHomepage());
					stmt2.setString(9, item.getFilePath());
					stmt2.setString(10, item.getExcludeYn());
					stmt2.setString(11, item.getCopyrightText());
					stmt2.setString(12, isEmpty(item.getBinaryName()) ? null : item.getBinaryName());
					stmt2.setString(13, isEmpty(item.getBinarySize()) ? null : item.getBinarySize());
					stmt2.setString(14, isEmpty(item.getBinaryNotice()) ? null : item.getBinaryNotice());
					stmt2.setString(15, isEmpty(item.getCustomBinaryYn()) ? null : item.getCustomBinaryYn());
					stmt2.setString(16, isEmpty(item.getRefPartnerId()) ? null : item.getRefPartnerId());
					stmt2.setString(17, isEmpty(item.getRefPrjId()) ? null : item.getRefPrjId());
					stmt2.setString(18, isEmpty(item.getRefBatId()) ? null : item.getRefBatId());
					stmt2.setString(19, isEmpty(item.getRefComponentId()) ? null : item.getRefComponentId());
					stmt2.setString(20, isEmpty(item.getReportFileId()) ? null : item.getReportFileId());
					stmt2.setString(21, isEmpty(item.getBatStringMatchPercentage()) ? null : item.getBatStringMatchPercentage());
					stmt2.setString(22, isEmpty(item.getBatPercentage()) ? null : item.getBatPercentage());
					stmt2.setString(23, isEmpty(item.getBatScore()) ? null : item.getBatScore());
					stmt2.setString(24, isEmpty(item.getObligationType()) ? null : item.getObligationType());
					stmt2.setString(25, isEmpty(item.getComments()) ? null : item.getComments());
					stmt2.setString(26, isEmpty(item.getDependencies()) ? null : item.getDependencies());
					stmt2.setString(27, isEmpty(item.getRefOssName()) ? null : item.getRefOssName());
					stmt2.setString(28, isEmpty(item.getTlsh()) ? null : item.getTlsh());
					stmt2.setString(29, isEmpty(item.getCheckSum()) ? null : item.getCheckSum());
					stmt2.setString(30, isEmpty(item.getPackageUrl()) ? null : item.getPackageUrl());
					stmt2.addBatch();
					gridMap.put(String.valueOf(idx), item.getGridId());
					
					if ((idx % 1000) == 0) {
						stmt2.executeBatch();
						ResultSet rs = stmt2.getGeneratedKeys();
						while (rs.next()) {
							int componentId = rs.getInt(1);
							componentIdMap.put(String.valueOf(rsIdx), String.valueOf(componentId));
							deleteRows.add(String.valueOf(componentId));
							rsIdx++;
						}
						
						stmt2.clearParameters();
						stmt2.clearBatch();
			            conn.commit();
					}
					
					idx++;
				}

				stmt2.executeBatch();
				
				ResultSet rs = stmt2.getGeneratedKeys();
				while (rs.next()) {
					int componentId = rs.getInt(1);
					componentIdMap.put(String.valueOf(rsIdx), String.valueOf(componentId));
					deleteRows.add(String.valueOf(componentId));
					rsIdx++;
				}
				
				stmt2.clearParameters();
				stmt2.clearBatch();
				
				conn.commit();
			}

			
			if (insertOssComponentLicenseList != null && insertOssComponentLicenseList.size() > 0) {
				Map<String, String> ossComponentIdMap = new HashMap<>();
				for (String key : gridMap.keySet()) {
					ossComponentIdMap.put(gridMap.get(key), componentIdMap.get(key));
				}
				
				query = "INSERT INTO OSS_COMPONENTS_LICENSE (COMPONENT_ID, LICENSE_ID, LICENSE_NAME, COPYRIGHT_TEXT, EXCLUDE_YN) VALUES (?,?,?,?,?);";
				stmt3 = conn.prepareStatement(query);
				
				idx = 1;
				for (OssComponentsLicense item : insertOssComponentLicenseList) {
					String componentId = item.getComponentId();
					if (componentId.contains(CoConstDef.GRID_NEWROW_DEFAULT_PREFIX) && ossComponentIdMap.containsKey(componentId)) {
						componentId = ossComponentIdMap.get(componentId);
					}
					
					stmt3.setString(1, componentId);
					stmt3.setString(2, item.getLicenseId());
					stmt3.setString(3, item.getLicenseName().trim());
					stmt3.setString(4, item.getCopyrightText());
					stmt3.setString(5, item.getExcludeYn());
					stmt3.addBatch();
					stmt3.clearParameters();
					
					if ((idx % 1000) == 0) {
						stmt3.executeBatch();
						stmt3.clearBatch();
			            conn.commit();
					}
					
					idx++;
				}

				stmt3.executeBatch() ;
				conn.commit();
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			try{
				if (stmt != null) {
					stmt.close();
				}
			} catch(SQLException se) {}
			
			try{
				if (stmt2 != null) {
					stmt2.close();
				}
			} catch(SQLException se) {}
			
			try{
				if (stmt3 != null) {
					stmt3.close();
				}
			} catch(SQLException se) {}
			
			if (conn != null) {
				try {
					conn.rollback();
					conn.close();
				} catch (Exception e2) {
					log.error(e2.getMessage(), e2);
				}
			}
		} finally {
			try{
				if (stmt != null) {
					stmt.close();
				}
			} catch(SQLException e) {}
			
			try {
				if (stmt2 != null) {
					stmt2.close();
				}
			} catch(SQLException e) {}
			
			try{
				if (stmt3 != null) {
					stmt3.close();
				}
			} catch(SQLException e) {}
			
			try{
				if (conn != null) {
					conn.close();
				}
			} catch(SQLException e) {}
		}
	}
	
	public void deletePreparedStatement(List<OssComponents> componentIdList) {
		Connection conn = null;
		PreparedStatement stmt = null;
		String query = "DELETE FROM OSS_COMPONENTS_LICENSE WHERE COMPONENT_ID = ?";
		
		try{
			Class.forName(JDBC_DRIVER);
			conn = DriverManager.getConnection(DB_URL,USERNAME,PASSWORD);
			conn.setAutoCommit(false);
			
			stmt = conn.prepareStatement(query);
			
			int idx = 1;
			for (OssComponents item : componentIdList) {
				stmt.setString(1, item.getComponentId());
				stmt.addBatch();
				stmt.clearParameters();
				
				if ((idx % 1000) == 0) {
					stmt.executeBatch();
					stmt.clearBatch();
					conn.commit();
				}
				
				idx++;
			}

			stmt.executeBatch() ;
			conn.commit();
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			try{
				if (stmt != null) {
					stmt.close();
				}
			} catch(SQLException e1) {}
			
			if (conn != null) {
				try {
					conn.rollback();
					conn.close();
				} catch (Exception e2) {
					log.error(e2.getMessage(), e2);
				}
			}
		} finally {
			try {
				if (stmt != null) {
					stmt.close();
				}
			} catch(SQLException e) {}
			
			try{
				if (conn != null) {
					conn.close();
				}
			} catch(SQLException e) {}
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	public void setLoadToList(Map<String, Object> map, String prjId) {
		List<OssComponents> rows = (List<OssComponents>) map.get("rows");
		int idx = 1;
		
		for (OssComponents row : rows) {
			row.setGridId("jqg" + String.valueOf(idx));
			row.setComponentId(null);
			row.setRefPartnerId(row.getReferenceId());
			row.setReferenceId(prjId);
			row.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
			row.setRefLoadedVal(prjId);
			
			idx++;
		}
		
		map.put("rows", rows);
	}
	
	@Override
	public Map<String, Object> changeProjectStatus(Project project) {
		Map<String, Object> resultMap = new HashMap<>();
		String resCd = "";
		
		try {
			resultMap = updateProjectStatus(project, false, false);
			if (resultMap.containsKey("androidMessage") || resultMap.containsKey("diffMap") || resultMap.containsKey("validMap")) {
				resCd = "20";
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			resCd = "20";
		}
		
		resultMap.put("resCd", resCd);
		return resultMap;
	}

	@Override
	public Map<String, Object> getDependencyTreeList(List<ProjectIdentification> ossComponents) {
		List<ProjectIdentificationTree> rtnDepTreeList = new LinkedList<>();
		List<ProjectIdentificationTree> depTreeList = new ArrayList<>();
		Map<String, String> packageUrlInfo = new HashMap<>();
		
		int length = 8;
		String treeId = "";
		String characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
		Random random = new Random();
		StringBuilder sb = new StringBuilder();
		
		for (ProjectIdentification bean : ossComponents) {
			if (!isEmpty(bean.getPackageUrl())) {
				packageUrlInfo.put(bean.getPackageUrl(), !isEmpty(bean.getDependencies()) ? bean.getDependencies() : "");
			}
		}
		
		int level = 0;
		for (ProjectIdentification bean : ossComponents) {
			if (!isEmpty(bean.getPackageUrl()) && avoidNull(bean.getComments()).trim().contains("direct")) {
				for (int i = 0; i < length; i++) {
					int index = random.nextInt(characters.length());
					sb.append(characters.charAt(index));        
				}
				treeId = sb.toString();
				sb = new StringBuilder();
				
				String dependencies = !isEmpty(bean.getDependencies()) ? bean.getDependencies() : "";
				ProjectIdentificationTree tree = new ProjectIdentificationTree(treeId, "", String.valueOf(level), bean.getPackageUrl(), dependencies, avoidNull(bean.getExcludeYn(), CoConstDef.FLAG_NO));
				if (!isEmpty(dependencies)) {
					tree.setExistDependency(true);
					depTreeList.add(tree);
				} else {
					tree.setExistDependency(false);
				}
				rtnDepTreeList.add(tree);
			}
		}
		
		collectDependencyTreeData(level, depTreeList, rtnDepTreeList, packageUrlInfo);
		Map<String, Object> rtnDepTreeMap = generateDependencyTreeMap(rtnDepTreeList);
		return rtnDepTreeMap;
	}

	private void collectDependencyTreeData(int level, List<ProjectIdentificationTree> depTreeList, List<ProjectIdentificationTree> rtnDepTreeList, Map<String, String> packageUrlInfo) {
		int lvl = level+1;
		int length = 8;
		String treeId = "";
		String characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
		Random random = new Random();
		StringBuilder sb = new StringBuilder();
		List<ProjectIdentificationTree> addDepTreeList = new ArrayList<>();
		
		for (ProjectIdentificationTree depTree : depTreeList) {
			if (!isEmpty(depTree.getDependencies())) {
				for (String packageUrl : depTree.getDependencies().split(",")) {
					for (int i = 0; i < length; i++) {
						int index = random.nextInt(characters.length());
						sb.append(characters.charAt(index));        
					}
					treeId = sb.toString();
					sb = new StringBuilder();
					
					String dependencies = !isEmpty(packageUrlInfo.get(packageUrl)) ? packageUrlInfo.get(packageUrl) : ""; 
					ProjectIdentificationTree tree = new ProjectIdentificationTree(treeId, depTree.getTreeId(), String.valueOf(lvl), packageUrl, dependencies, depTree.getExcludeYn());
					if (!isEmpty(dependencies)) {
						tree.setExistDependency(true);
						if (lvl <= 4) {
							addDepTreeList.add(tree);
						} else {
							tree.setPackageUrl(tree.getPackageUrl() + " ...");
						}
					} else {
						tree.setExistDependency(false);
					}
					rtnDepTreeList.add(tree);
				}
			}
		}
		
		if (lvl <= 4) {
			collectDependencyTreeData(lvl, addDepTreeList, rtnDepTreeList, packageUrlInfo);
		}
	}
	
	private Map<String, Object> generateDependencyTreeMap(List<ProjectIdentificationTree> rtnDepTreeList) {
		Map<String, Object> rtnTreeMap = new HashMap<>();
		if (!CollectionUtils.isEmpty(rtnDepTreeList)) {
			List<Integer> levelList = rtnDepTreeList.stream().distinct().map(e -> Integer.parseInt(e.getLevel())).collect(Collectors.toList());
			Collections.sort(levelList, Collections.reverseOrder());
			int maxLvl = levelList.get(0);
			
			rtnTreeMap.put("maxLvl", maxLvl);
			for (int i=0; i<=maxLvl; i++) {
				String lvl = String.valueOf(i);
				List<ProjectIdentificationTree> lvlList = rtnDepTreeList.stream().filter(e -> e.getLevel().equals(lvl)).collect(Collectors.toList());
				rtnTreeMap.put("lvl_" + lvl , lvlList);
			}
		}
		
		return rtnTreeMap;
	}

	public void updateSecurityPerson(Project project) {
		projectMapper.updateSecurityPerson(project);
	}

	@Override
	public boolean initAutoReview(String prjId, String userId, Integer jobSeq) {
		log.info("[CoReviewer][PRJ-" + prjId + "] Click CoReviewer");
		if (isEmpty(userId)) {
			ossService.setOssAnalysisStatus(prjId);
		} else {
			ossService.setOssAnalysisStatus(prjId, userId, jobSeq);
		}
		
        String userName = !isEmpty(userId) ? userId : loginUserName();
        String targetName = CoConstDef.CD_CHECK_OSS_IDENTIFICATION;
        
        if (prjId.contains("3rd_")){
        	prjId = prjId.substring(4);
            targetName = CoConstDef.CD_CHECK_OSS_PARTNER;
        }
        
        String status = checkStatus(prjId, targetName);
        t2UserService.changeSession(userName);
        
        if (status.equals("REQ")) {
            switch(targetName.toUpperCase()){
                case CoConstDef.CD_CHECK_OSS_IDENTIFICATION:
                    Project prj = new Project();
                    prj.setPrjId(prjId);
                    prj.setIdentificationStatus("REV");
                    Map<String, Object> resultMap = new HashMap<>();
                    try {
                        resultMap = updateProjectStatus(prj, false, false);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                    updateProjectNotification(prj, resultMap);
                    break;
                case CoConstDef.CD_CHECK_OSS_PARTNER:
                    PartnerMaster partnerMaster = new PartnerMaster();
                    partnerMaster.setPartnerId(prjId);
                    partnerMaster.setStatus("REV");
                    partnerService.changeStatus(partnerMaster);
                    break;
            }
        }
        t2UserService.changeSession("OSPO");
        
        return initAutoReviewCheckOssName(prjId, targetName);
	}

	@SuppressWarnings("unchecked")
	private boolean initAutoReviewCheckOssName(String prjId, String targetName) {
        String status = checkStatus(prjId, targetName);
        if (status.equals("REV")) {
            log.info("[CoReviewer][PRJ-" + prjId + "] Start Check Oss Name");
            Map<String, Object> resMap = new HashMap<>();
            ProjectIdentification paramBean = new ProjectIdentification();
            Map<String, String> diffMap = new HashMap<>();
            Map<String, String> validMap = new HashMap<>();
            List<String> exceptComponents = new ArrayList<>();
            paramBean.setReferenceId(prjId);
            String refId = "";
            switch(targetName.toUpperCase()){
                case CoConstDef.CD_CHECK_OSS_IDENTIFICATION:
                    String[] referenceDiv = new String[] {CoConstDef.CD_DTL_COMPONENT_ID_SRC, CoConstDef.CD_DTL_COMPONENT_ID_BIN, CoConstDef.CD_DTL_COMPONENT_ID_DEP, CoConstDef.CD_DTL_COMPONENT_ID_ANDROID};
                    for (int i=0; i<referenceDiv.length; i++) {
                        exceptComponents.clear();
                        paramBean.setReferenceDiv(referenceDiv[i]);
                        resMap = ossService.getCheckOssNameAjax(paramBean, targetName, false);
                        diffMap = (Map<String, String>) resMap.get("diffMap");
                        if (diffMap != null) {
                            for (String key : diffMap.keySet()) {
                                if (key.indexOf("downloadLocation") == 0) {
                                    exceptComponents.add(key.split("[.]")[1]);
                                }
                            }
                        }
                        validMap = (Map<String, String>) resMap.get("validMap");
                        if(validMap != null) {
                            for(String key : validMap.keySet()) {
                                if(key.indexOf("ossVersion") == 0 ) {
                                    exceptComponents.add(key.split("[.]")[1]);
                                }
                            }
                        }
                        exceptComponents = exceptComponents.stream().distinct().collect(Collectors.toList());
                        if (resMap.containsKey("list")) {
                        	List<ProjectIdentification> prjList = (List<ProjectIdentification>) resMap.get("list");
                            List<ProjectIdentification> changeList = new ArrayList<>();
                        	if (!CollectionUtils.isEmpty(prjList)) {
                        		for (ProjectIdentification prj : prjList) {
                                    if (prj.getCheckName().indexOf("|") > -1 || exceptComponents.contains(prj.getComponentId())
                                            || prj.getLicenseName().toUpperCase().equals("LGE PROPRIETARY LICENSE") || prj.getLicenseName().toUpperCase().equals("OTHER PROPRIETARY LICENSE")) {
                                        continue;
                                    }
                                    prj.setRefPrjId(prjId);
                                    prj.setReferenceId(refId);
                                    changeList.add(prj);
                                }

                        		Map<String, Object> save = ossService.saveOssCheckName(changeList, targetName);
                                if (!(boolean) save.get("isValid")) {
                                    return false;
                                }
                                if (save.containsKey("commentId") && save.get("commentId") != null) {
                                    refId = (String) save.get("commentId");
                                }
                            }
                        }
                    }
                    
                    Project project = new Project();
                    project.setPrjId(prjId);
                    Project projectDetail = getProjectDetail(project);
                    if (projectDetail.getNoticeType().equals(CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED)) {
                        registBom(prjId, "Y", new ArrayList<>(), new ArrayList<>(), null, false, true );
                    } else{
                        registBom(prjId, "Y", new ArrayList<>(), new ArrayList<>());
                    }
                    break;
                case CoConstDef.CD_CHECK_OSS_PARTNER:
                    paramBean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_PARTNER);
                    resMap = ossService.getCheckOssNameAjax(paramBean, targetName, false);
                    diffMap = (Map<String, String>) resMap.get("diffMap");
                    if(diffMap != null) {
                        for (String key : diffMap.keySet()) {
                            if (key.indexOf("downloadLocation") == 0) {
                                exceptComponents.add(key.split("[.]")[1]);
                            }
                        }
                    }
                    validMap = (Map<String, String>) resMap.get("validMap");
                    if(validMap != null) {
                        for(String key : validMap.keySet()) {
                            if(key.indexOf("ossVersion") == 0 ) {
                                exceptComponents.add(key.split("[.]")[1]);
                            }
                        }
                    }
                    exceptComponents = exceptComponents.stream().distinct().collect(Collectors.toList());
                    if (resMap.containsKey("list")) {
                    	List<ProjectIdentification> prjList = (List<ProjectIdentification>) resMap.get("list");
                    	if (!CollectionUtils.isEmpty(prjList)) {
                    		for (ProjectIdentification prj : prjList) {
                                if (prj.getCheckName().indexOf("|") > -1 || exceptComponents.contains(prj.getComponentId())) {
                                    continue;
                                }
                                prj.setRefPrjId(refId);
                                prj.setReferenceId(prjId);
                            }
                    		
                    		Map<String, Object> save = ossService.saveOssCheckName(prjList, targetName);
                            if (!(boolean) save.get("isValid")) {
                                return false;
                            }
                            if (save.get("commentId") != null){
                                refId = (String) save.get("commentId");
                            }
                        }
                    }
                    registBom(prjId, "Y", new ArrayList<>(), new ArrayList<>(), null, false, false, true);
                    break;
            }
       }
        return true;
    }

	@Override
	public void updateProjectNotification(Project project, Map<String, Object> param) {
		if (param != null) {
			String mailType = (String) param.get("mailType");
			String userComment = (String) param.get("userComment");
			String commentDiv = (String) param.get("commentDiv");
			String status = (String) param.get("status");
			String loginUserName = (String) param.get("loginUserName");
			if (isEmpty(loginUserName)) {
				loginUserName = project.getLoginUserName();
			}
			if (!isEmpty(loginUserName)) {
				project.setLoginUserName(loginUserName);
				project.setModifier(loginUserName);
			}
			
			try {
				History h = new History();
				h = work(project);
				h.sethAction(CoConstDef.ACTION_CODE_UPDATE);
				project = (Project) h.gethData();
				h.sethEtc(project.etcStr());
				historyService.storeData(h);
			} catch (Exception e) {
				log.error(e.getMessage(), e);
			}
			
			if(!isEmpty(mailType)) {
				try {
					
					CoMail mailBean = new CoMail(mailType);
					mailBean.setParamPrjId(project.getPrjId());
					mailBean.setComment(userComment);
					if (!isEmpty(loginUserName)) {
						mailBean.setLoginUserName(loginUserName);
						mailBean.setModifier(loginUserName);
					}
					
					CoMailManager.getInstance().sendMail(mailBean);
				} catch (Exception e) {
					log.error(e.getMessage(), e);
				}
			}
			
			if (!isEmpty(avoidNull(userComment).trim())) {
				try {
					CommentsHistory commHisBean = new CommentsHistory();
					commHisBean.setReferenceDiv(commentDiv);
					commHisBean.setReferenceId(project.getPrjId());
					commHisBean.setContents(userComment);
					commHisBean.setStatus(status);
					if (!isEmpty(loginUserName)) {
						commHisBean.setLoginUserName(loginUserName);
						commHisBean.setModifier(loginUserName);
					}
					log.info(status + " 상태 comment 저장!!");
					commentService.registComment(commHisBean);
				} catch (Exception e) {
					log.error(e.getMessage(), e);
				}
			} else if (!isEmpty(status)) {
				try {
					CommentsHistory commHisBean = new CommentsHistory();
					commHisBean.setReferenceDiv(commentDiv);
					commHisBean.setReferenceId(project.getPrjId());
					commHisBean.setContents(userComment);
					commHisBean.setStatus(status);
					if (!isEmpty(loginUserName)) {
						commHisBean.setLoginUserName(loginUserName);
						commHisBean.setModifier(loginUserName);
					}
					log.info("comment empty, " + status + " 상태 comment 저장!!");
					commentService.registComment(commHisBean);
				} catch (Exception e) {
					log.error(e.getMessage(), e);
				}
			}
		}
	}

	@SuppressWarnings("unchecked")
	private String checkStatus(String prjId, String targetName) {
		String status = "";
        switch(targetName.toUpperCase()) {
            case CoConstDef.CD_CHECK_OSS_IDENTIFICATION:
                Project prj = new Project();
                prj.setPrjId(prjId);
                prj.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
                status = getProjectDetail(prj).getIdentificationStatus();
                break;

            case CoConstDef.CD_CHECK_OSS_PARTNER:
                PartnerMaster p = new PartnerMaster();
                p.setPartnerName(prjId);
                Map<String, Object> a = partnerService.getPartnerMasterList(p);
                List<PartnerMaster> list = (List<PartnerMaster>) a.get("rows");
                PartnerMaster partnerMaster = list.get(0);
                status = partnerMaster.getStatus();
                break;
        }
        return status;
	}

	@Override
	public Map<String, Object> requestProjectPermission(String prjId, String comment, String userId, String status) {
		Map<String, Object> rtnMap = new HashMap<>();

		try {
			T2Users user = new T2Users();
			user.setUserId(userId);
			user = t2UserService.getUser(user);

			String en = "";
			String ko = "";

			String mailType = "";

			if (CoConstDef.ACTION_CODE_CANCELED.equals(status)) {
				projectMapper.cancelRequestPermission(prjId, userId);

				// send mail
				en = messageSource.getMessage("msg.common.cancel.permission", null, Locale.ENGLISH);
				en = en.replace("User", user.getUserName());
				ko = messageSource.getMessage("msg.common.cancel.permission", null, Locale.KOREAN);
				ko = ko.replace("User", user.getUserName());

				mailType = !prjId.startsWith("3rd_") ? CoConstDef.CD_MAIL_PROJECT_CANCEL_REQUEST_PERMISSION : CoConstDef.CD_MAIL_PARTNER_CANCEL_REQUEST_PERMISSION;
				CoMail mailBean = new CoMail(mailType);
				mailBean.setLoginUserName(userId);
				if (!prjId.startsWith("3rd_")) {
					mailBean.setParamPrjId(prjId);
				} else {
					mailBean.setParamPartnerId(prjId.replaceFirst("3rd_", ""));
				}
				mailBean.setComment("<p>" + en + "<br>" + ko + "</p>");
				CoMailManager.getInstance().sendMail(mailBean);

				rtnMap.put("isValid", true);
			} else {
				// exists permission request information
				int cnt = projectMapper.checkRequestProjectPermission(prjId, userId, status);
				if (cnt == 0) {
					// Save permission request information
					projectMapper.insertRequestProjectPermission(prjId, userId, status);

					// send mail
					en = messageSource.getMessage("msg.common.approve.permission", null, Locale.ENGLISH);
					en = en.replace("User", user.getUserName());
					ko = messageSource.getMessage("msg.common.approve.permission", null, Locale.KOREAN);
					ko = ko.replace("User", user.getUserName());
					if (!isEmpty(comment)) {
						comment += "<br>";
					}
					comment += "<p>" + en + "<br>" + ko + "</p>";

					mailType = !prjId.startsWith("3rd_") ? CoConstDef.CD_MAIL_PROJECT_REQUEST_PERMISSION : CoConstDef.CD_MAIL_PARTNER_REQUEST_PERMISSION;
					CoMail mailBean = new CoMail(mailType);
					mailBean.setLoginUserName(userId);
					if (!prjId.startsWith("3rd_")) {
						mailBean.setParamPrjId(prjId);
					} else {
						mailBean.setParamPartnerId(prjId.replaceFirst("3rd_", ""));
					}
					mailBean.setComment(comment);
					CoMailManager.getInstance().sendMail(mailBean);

					rtnMap.put("isValid", true);
				} else {
					rtnMap.put("isValid", false);
					rtnMap.put("msg", "You have already requested editing access to this project. The Creator/Editor will review your request.");
				}
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			rtnMap.put("isValid", false);
		}
		return rtnMap;
	}
		
	public Map<String, Object> getIdentificationAddList(Project project) {
		Map<String, Object> rtnMap = new HashMap<>();
		Map<String, Integer> countMap = new LinkedHashMap<>();
		List<Map<String, Object>> rtnList = new ArrayList<>();
		
		if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(project.getReferenceDiv())) {
			String[] referenceDivs = new String[] {CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, CoConstDef.CD_DTL_COMPONENT_ID_DEP, CoConstDef.CD_DTL_COMPONENT_ID_SRC, CoConstDef.CD_DTL_COMPONENT_ID_BIN};
			
			Map<String, String> refDivNameMap = new HashMap<>();
			refDivNameMap.put(CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, "3rdParty");
			refDivNameMap.put(CoConstDef.CD_DTL_COMPONENT_ID_DEP, "DEP");
			refDivNameMap.put(CoConstDef.CD_DTL_COMPONENT_ID_SRC, "SRC");
			refDivNameMap.put(CoConstDef.CD_DTL_COMPONENT_ID_BIN, "BIN");
			
			Project param = new Project();
			param.setPrjId(project.getPrjId());
			
			Map<String, Map<String, Object>> prjAddMap = new HashMap<>();
			Map<String, Map<String, Object>> fileAddMap = new HashMap<>();
			
			int prjCnt = 0;
			int fileCnt = 0;
			
			int partyCnt = 0;
			int depCnt = 0;
			int srcCnt = 0;
			int binCnt = 0;
			
			List<PartnerMaster> partnerList = partnerMapper.select3rdMapList(project);
			if (CollectionUtils.isNotEmpty(partnerList)) {
				for (PartnerMaster bean : partnerList) {
					int existCnt = projectMapper.checkAddProject(project.getPrjId(), bean.getPartnerId(), CoConstDef.CD_DTL_COMPONENT_ID_PARTNER);
					String softwareName = bean.getPartnerName() + " - " + bean.getSoftwareName();
					if (!isEmpty(bean.getSoftwareVersion())) {
						softwareName += "(" + bean.getSoftwareVersion() + ")";
					}
					String loadedTab = "";
					if (existCnt > 0) {
						loadedTab = "3rdParty(" + existCnt + ")";
						partyCnt += existCnt;
					} else {
						loadedTab = "3rdParty(" + bean.getComponentCount() + ")";
						partyCnt += Integer.parseInt(avoidNull(bean.getComponentCount(), "0"));
					}
					
					Map<String, Object> map = new LinkedHashMap<>();
					map.put("item", "3rd-" + bean.getPartnerId());
					map.put("loadedItem", softwareName);
					map.put("loadedTab", loadedTab);
					prjAddMap.put("3rd-" + bean.getPartnerId(), map);
				}
			}
			
			for (String referenceDiv : referenceDivs) {
				param.setReferenceDiv(referenceDiv);
				
				List<Project> list = projectMapper.selectAddList(param);
				List<Map<String, Object>> fileList = projectMapper.selectFileList(param);
				
				if (CollectionUtils.isNotEmpty(list)) {
					for (Project bean : list) {
						int existCnt = projectMapper.checkAddProject(project.getPrjId(), bean.getReferenceId(), referenceDiv);
						String componentCount = String.valueOf(existCnt);
						if (existCnt == 0) {
							componentCount = bean.getComponentCount();
						}
						
						if (prjAddMap.containsKey(bean.getReferenceId())) {
							Map<String, Object> existsMap = prjAddMap.get(bean.getReferenceId());
							String loadedTab = (String) existsMap.get("loadedTab");
							if (loadedTab.indexOf(refDivNameMap.get(referenceDiv)) == -1) {
								loadedTab += "," + refDivNameMap.get(referenceDiv) + "(" + componentCount + ")";
								existsMap.put("loadedTab", loadedTab);
							}
							prjAddMap.put(bean.getReferenceId(), existsMap);
						} else {
							String prjName = bean.getPrjName();
							if (!isEmpty(bean.getPrjVersion())) {
								prjName += "(" + bean.getPrjVersion() + ")";
							}
							String loadedTab = refDivNameMap.get(referenceDiv);
							loadedTab += "(" + componentCount + ")";
							
							Map<String, Object> map = new LinkedHashMap<>();
							map.put("id", "prj-" + bean.getReferenceId());
							map.put("item", "prj-" + bean.getReferenceId());
							map.put("loadedItem", prjName);
							map.put("loadedTab", loadedTab);
							prjAddMap.put(bean.getReferenceId(), map);
						}
						
						switch (referenceDiv) {
							case CoConstDef.CD_DTL_COMPONENT_ID_PARTNER : partyCnt += Integer.parseInt(componentCount);
								break;
							case CoConstDef.CD_DTL_COMPONENT_ID_DEP : depCnt += Integer.parseInt(componentCount);
								break;
							case CoConstDef.CD_DTL_COMPONENT_ID_SRC : srcCnt += Integer.parseInt(componentCount);
								break;
							case CoConstDef.CD_DTL_COMPONENT_ID_BIN : binCnt += Integer.parseInt(componentCount);
								break;
							default :
								break;
						}
					}
				}
				
				if (CollectionUtils.isNotEmpty(fileList)) {
					for (Map<String, Object> file : fileList) {
						String fileNm = (String) file.get("fileNm");
						int fileSeq = (int) file.get("fileSeq");
						int componentCount = (int) file.get("componentCount");
						String key = String.valueOf(fileSeq) + "_" + (String) file.get("fileNm");
						
						if (fileAddMap.containsKey(key)) {
							Map<String, Object> existsMap = fileAddMap.get(key);
							String loadedTab = (String) existsMap.get("loadedTab");
							if (loadedTab.indexOf(refDivNameMap.get(referenceDiv)) == -1) {
								loadedTab += "," + refDivNameMap.get(referenceDiv) + "(" + String.valueOf(componentCount) + ")";
								existsMap.put("loadedTab", loadedTab);
							}
							fileAddMap.put(key, existsMap);
						} else {
							String logiNm = (String) file.getOrDefault("logiNm", "");
							String regId = (String) file.getOrDefault("regId", "");
							String regDt = (String) file.getOrDefault("regDt", "");
							String loadedTab = refDivNameMap.get(referenceDiv);
							loadedTab += "(" + String.valueOf(componentCount) + ")";
							
							Map<String, Object> map = new LinkedHashMap<>();
							map.put("id", "FILE-" + fileSeq);
							map.put("item", "FILE");
							map.put("loadedItem", fileNm);
							map.put("loadedTab", loadedTab);
							map.put("fileSeq", fileSeq);
							map.put("logiNm", logiNm);
							map.put("regId", regId);
							map.put("regDt", regDt);
							fileAddMap.put(key, map);
						}
						
						switch (referenceDiv) {
							case CoConstDef.CD_DTL_COMPONENT_ID_PARTNER : partyCnt += componentCount;
								break;
							case CoConstDef.CD_DTL_COMPONENT_ID_DEP : depCnt += componentCount;
								break;
							case CoConstDef.CD_DTL_COMPONENT_ID_SRC : srcCnt += componentCount;
								break;
							case CoConstDef.CD_DTL_COMPONENT_ID_BIN : binCnt += componentCount;
								break;
							default :
								break;
						}
					}
				}
			}
			if (MapUtils.isNotEmpty(prjAddMap)) {
				prjCnt = prjAddMap.keySet().size();
				rtnList = prjAddMap.values().stream().collect(Collectors.toList());
			}
			if (MapUtils.isNotEmpty(fileAddMap)) {
				fileCnt = fileAddMap.keySet().size();
				if (CollectionUtils.isNotEmpty(rtnList)) {
					rtnList.addAll(fileAddMap.values().stream().collect(Collectors.toList()));
				} else {
					rtnList = fileAddMap.values().stream().collect(Collectors.toList());
				}
			}
			countMap.put("3rdParty", partyCnt);
			countMap.put("DEP", depCnt);
			countMap.put("SRC", srcCnt);
			countMap.put("BIN", binCnt);
			countMap.put("Project", prjCnt);
			countMap.put("FILE", fileCnt);
		} else {
			
		}
		
		rtnMap.put("counts", countMap);
		rtnMap.put("rows", rtnList);
		
		return rtnMap;
	}

	@Override
	public void setFileAddList(T2File uploadFile, Project project, String readType, int depComponentCount, int srcComponentCount, int binComponentCount, boolean isDepLoaded, boolean isSrcLoaded, boolean isBinLoaded) {
		Project param = new Project();
		param.setPrjId(project.getPrjId());
		param.setIdentificationCsvFileSeq(uploadFile.getFileSeq());
		param.setIdentificationCsvFileId(uploadFile.getFileId());
		
		if (project != null && isEmpty(project.getIdentificationCsvFileId())) {
			updateFileId(param);
		}
		
		Map<String, String> componentCountMap = null;
		if (CoConstDef.CD_DTL_COMPONENT_ID_BOM.equals(readType)) {
			componentCountMap = new LinkedHashMap<>();
			if (isDepLoaded) {
				componentCountMap.put(CoConstDef.CD_DTL_COMPONENT_ID_DEP, String.valueOf(depComponentCount));
			}
			if (isSrcLoaded) {
				componentCountMap.put(CoConstDef.CD_DTL_COMPONENT_ID_SRC, String.valueOf(srcComponentCount));
			}
			if (isBinLoaded) {
				componentCountMap.put(CoConstDef.CD_DTL_COMPONENT_ID_BIN, String.valueOf(binComponentCount));
			}
			
			for (String referenceDiv : componentCountMap.keySet()) {
				String cnt = componentCountMap.get(referenceDiv);
				param.setReferenceDiv(referenceDiv);
				param.setComponentCount(cnt);
				projectMapper.insertFileAddList(param);
			}
		} else {
			
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	public void deleteIdentificationUploadFile(HashMap<String, Object> param) {
		String prjId = (String) param.get("prjId");
		
		Project project = new Project();
		project.setPrjId(prjId);
		List<Map<String, Object>> delFileList = new ArrayList<>();
		
		if (param.containsKey("reset")) {
			delFileList = projectMapper.selectFileList(project);
			
			List<String> fileSeqList = new ArrayList<>();
			List<String> itemList = (List<String>) param.get("items");
			for (String item : itemList) {
				if (item.startsWith("FILE")) {
					fileSeqList.add(item.split("-")[1]);
				}
			}
			if (CollectionUtils.isNotEmpty(fileSeqList)) {
				delFileList = delFileList.stream().filter(e -> fileSeqList.stream().anyMatch(f -> f.equals(String.valueOf(e.get("fileSeq"))))).collect(Collectors.toList());
			}
		} else {
			String fileSeq = (String) param.get("fileSeq");
			List<String> referenceDivs = (List<String>) param.get("referenceDiv");
			
			// delete project file list
			for (String referenceDiv : referenceDivs) {
				Map<String, Object> map = new HashMap<>();
				map.put("fileSeq", fileSeq);
				map.put("referenceDiv", referenceDiv);
				delFileList.add(map);
			}
		}
		
		for (Map<String, Object> delFileInfo : delFileList) {
			String referenceDiv = String.valueOf(delFileInfo.get("referenceDiv"));
			String fileSeq = String.valueOf(delFileInfo.get("fileSeq"));
			String refFileSeq = projectMapper.selectRefFileSeq(fileSeq);
			String fileSeqStr = fileSeq;
			if (!isEmpty(refFileSeq)) {
				fileSeqStr = refFileSeq;
			}
			projectMapper.deleteProjectFileList(prjId, referenceDiv, fileSeqStr);
			projectMapper.deleteLoadedOssComponents(prjId, referenceDiv, fileSeqStr);
			
			// delete Physical File
			T2File file = fileService.selectFileInfo(fileSeqStr);
			if (file != null) {
				int cnt = projectMapper.selectProjectFileList(prjId, file.getFileId());
				List<T2File> delFile = new ArrayList<>();
				if (cnt == 0) {
					delFile.add(file);
					
					project.setPrjId(prjId);
					project.setIdentificationCsvFileFlag(CoConstDef.FLAG_YES);
					projectMapper.updateFileId2(project);
				}
				if (!isEmpty(refFileSeq)) {
					T2File fileInfo = fileService.selectFileInfo(fileSeq);
					if (fileInfo != null) {
						delFile.add(fileInfo);
					}
				}
				deleteFiles(delFile, CoConstDef.CD_CHECK_OSS_IDENTIFICATION);
			}
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	public void deleteIdentificationUploadSearchData(HashMap<String, Object> param) {
		String prjId = (String) param.get("prjId");
		if (param.containsKey("reset")) {
			// project
			List<Project> projectAddList = projectMapper.selectProjectAddList(prjId, null);
			
			List<String> prjCheckList = new ArrayList<>();
			List<String> parCheckList = new ArrayList<>();
			List<String> itemList = (List<String>) param.get("items");
			for (String item : itemList) {
				if (item.toUpperCase().startsWith("PRJ")) {
					prjCheckList.add(item.split("-")[1]);
				} else if (item.toUpperCase().startsWith("3RD")) {
					parCheckList.add(item.split("-")[1]);
				}
			}
			if (CollectionUtils.isNotEmpty(prjCheckList)) {
				projectAddList = projectAddList.stream().filter(e -> prjCheckList.stream().anyMatch(p -> p.equals(e.getReferenceId()))).collect(Collectors.toList());
			}
			if (CollectionUtils.isNotEmpty(projectAddList)) {
				for (Project bean : projectAddList) {
					projectMapper.deleteProjectAddList(prjId, bean.getReferenceId(), bean.getReferenceDiv());
					int result = projectMapper.deleteLoadedOssComponents(prjId, bean.getReferenceDiv(), bean.getReferenceId());
					if (result == 0) {
						projectMapper.removeLoadedOssComponents(prjId, bean.getReferenceDiv(), bean.getReferenceId());
					}
				}
			}
			
			// partner
			List<PartnerMaster> partnerAddList = partnerMapper.selectThirdPartyMapList(prjId);
			if (CollectionUtils.isNotEmpty(parCheckList)) {
				partnerAddList = partnerAddList.stream().filter(e -> parCheckList.stream().anyMatch(p -> p.equals(e.getPartnerId()))).collect(Collectors.toList());
			}
			if (CollectionUtils.isNotEmpty(partnerAddList)) {
				for (PartnerMaster bean : partnerAddList) {
					projectMapper.deleteProjectPartnerAddList(prjId, bean.getPartnerId());
					int result = projectMapper.deleteLoadedOssComponents(prjId, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, bean.getPartnerId());
					if (result == 0) {
						projectMapper.removeLoadedOssComponents(prjId, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, bean.getPartnerId());
					}
				}
			}
		} else {
			String referenceId = (String) param.get("referenceId");
			
			boolean isProject = referenceId.startsWith("prj-") ? true : false;
			referenceId = referenceId.split("-")[1];
			
			if (isProject) {
				// delete loaded project
				List<String> referenceDivs = (List<String>) param.get("referenceDiv");
				for (String referenceDiv : referenceDivs) {
					projectMapper.deleteProjectAddList(prjId, referenceId, referenceDiv);
					int result = projectMapper.deleteLoadedOssComponents(prjId, referenceDiv, referenceId);
					if (result == 0) {
						projectMapper.removeLoadedOssComponents(prjId, referenceDiv, referenceId);
					}
				}
			} else {
				// delete loaded partner
				projectMapper.deleteProjectPartnerAddList(prjId, referenceId);
				int result = projectMapper.deleteLoadedOssComponents(prjId, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, referenceId);
				if (result == 0) {
					projectMapper.removeLoadedOssComponents(prjId, CoConstDef.CD_DTL_COMPONENT_ID_PARTNER, referenceId);
				}
			}
		}
	}

	public void sendMailInactiveProject() {
		// 6개월 전 modified date를 가진 프로젝트 조회
		List<Project> inactiveProjects = projectMapper.selectProjectsModifiedBeforeMonths(6);

		if (inactiveProjects != null && !inactiveProjects.isEmpty()) {
			log.info("Found " + inactiveProjects.size() + " inactive projects (not modified for 6 months)");

			for (Project project : inactiveProjects) {
				try {
					CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_INACTIVE_NOTIFICATION);
					String _tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_INACTIVE_NOTIFICATION));
					mailBean.setComment(_tempComment);
					mailBean.setParamPrjId(project.getPrjId());
					mailBean.setParamPrjInfo(project);
					CoMailManager.getInstance().sendMail(mailBean);

				} catch (Exception e) {
					log.error("Error sending inactive notification email for project: " + project.getPrjId(), e);
				}
			}
		} else {
			log.info("No inactive projects found (not modified for 6 months)");
		}
	}
	
    public void updateRequestProjectPermission(String prjId, String userId, String status, String rejPerUserNm) {
    	projectMapper.updateRequestProjectPermission(prjId, userId, status, rejPerUserNm);
    }

	@Override
	public void sbomComparisonService(ProjectIdentification bean, List<ProjectIdentification> bomList) {
		try {
			List<ProjectIdentification> rejectedBomList = projectMapper.selectOssComponentsSnapshot(bean);
			if (CollectionUtils.isNotEmpty(rejectedBomList)) {
				List<ProjectIdentification> list = new ArrayList<>();
				if (CollectionUtils.isNotEmpty(bomList)) {
					list = bomList.stream().collect(Collectors.collectingAndThen(Collectors.toMap(p -> Arrays.asList(p.getOssName(), p.getOssVersion(), p.getLicenseName()), p -> p, (existing, replacement) -> existing), dataMap -> new ArrayList<>(dataMap.values())));
				}
				List<Map<String, String>> bomCompareListExcel = getBomCompare(rejectedBomList, list, "excel");
				boolean hasSameStatus = bomCompareListExcel.stream().anyMatch(map -> "same".equalsIgnoreCase(String.valueOf(map.get("status"))));
				String fileName = ExcelDownLoadUtil.getExcelDownloadFileName(bean, bomCompareListExcel);
				String comments = "SBOM Compare";
				
				if (hasSameStatus) {
					comments += " - SAME"; 
				} else {
					Map<String, Long> statusCounts = bomCompareListExcel.stream().filter(map -> map.get("status") != null).collect(Collectors.groupingBy(map -> map.get("status"), Collectors.counting()));
					long addCount = statusCounts.getOrDefault("add", 0L);
					long deleteCount = statusCounts.getOrDefault("delete", 0L);
					long changeCount = statusCounts.getOrDefault("change", 0L);
					comments += " - ADD : " + String.valueOf(addCount) + ", DELETE : " + String.valueOf(deleteCount) + " , UPDATE : " + String.valueOf(changeCount);
				}
				try {
					CoMail mailBean = new CoMail(CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM.equals(bean.getReferenceDiv()) ? CoConstDef.CD_MAIL_TYPE_PARTNER_IDENTIFICATION_BOM_COMPARE : CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_BOM_COMPARE);
					if (!CoConstDef.CD_DTL_COMPONENT_PARTNER_BOM.equals(bean.getReferenceDiv())) {
						mailBean.setParamPrjId(bean.getReferenceId());
					} else {
						mailBean.setParamPartnerId(bean.getReferenceId());
					}
					if (!hasSameStatus) {
						mailBean.setAttachmentFileName(fileName);
					}
					mailBean.setComment(comments);
					mailBean.setReceiveFlag("R");
					CoMailManager.getInstance().sendMail(mailBean);
				} catch (Exception e) {
					log.error("Error sending bom compare email for project: " + bean.getReferenceId());
				}
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
	}

	@Override
	public void replaceOssComponentsSnapshots(ProjectIdentification bean, List<ProjectIdentification> bomList, boolean shouldMerge) {
		List<ProjectIdentification> groupBomList = bomList.stream().collect(Collectors.collectingAndThen(Collectors.toMap(p -> Arrays.asList(p.getOssName(), p.getOssVersion(), p.getLicenseName()), p -> p, (existing, replacement) -> existing), dataMap -> new ArrayList<>(dataMap.values())));
		projectMapper.deleteOssComponentsSnapshot(bean);
		
		int batchSize = 1000; 
        int totalSize = groupBomList.size();

        for (int i = 0; i < totalSize; i += batchSize) {
            int end = Math.min(i + batchSize, totalSize);
            List<ProjectIdentification> batchList = groupBomList.subList(i, end);
            projectMapper.insertOssComponentsSnapshot(batchList);
        }
	}

	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> validateAnalysisProgress(Map<String, Object> param) {
		Map<String, Object> rtnMap = new HashMap<>();
		String prjId = String.valueOf(param.getOrDefault("prjId", ""));
		String processor = String.valueOf(param.getOrDefault("processor", ""));
		
		if (isEmpty(prjId) || isEmpty(flScanServiceUrl)) {
	        return rtnMap;
	    }
		
		List<String> ossComponentIdList = null;
		ObjectMapper mapper = new ObjectMapper();

	    try {
	    	ossComponentIdList = ossService.selectAnalysisListWithoutCoReviewer(prjId);
	    	
	        String requestUrl = flScanServiceUrl + "/api/project/" + prjId + "/status";
	        String response = internalApiRestTemplate.getForObject(requestUrl, String.class);
	        Map<String, Object> statusMap = mapper.readValue(response, new TypeReference<Map<String, Object>>() {});
	        String apiStatus = String.valueOf(statusMap.getOrDefault("project_status", ""));
	        String ossAnalysisStatus = avoidNull(ossService.getOssAnalysisStatus(prjId), "");
	        rtnMap.put("ossAnalysisStatus", ossAnalysisStatus);
	        rtnMap.put("coReviewerStatus", apiStatus);

	        if (!"PROGRESS".equalsIgnoreCase(ossAnalysisStatus) || !"None".equalsIgnoreCase(apiStatus)) {
	            return rtnMap;
	        }

			if (CollectionUtils.isEmpty(ossComponentIdList)) {
		        log.info("No OSS components pending co-review for project: {}", prjId);
		        return rtnMap;
		    }
	        
	        String logUrl = flScanServiceUrl + "/api/project/" + prjId + "/logs";
	        ResponseEntity<Resource> responseResource = internalApiRestTemplate.getForEntity(logUrl, Resource.class);
	        
	        if (!responseResource.getStatusCode().is2xxSuccessful() || responseResource.getBody() == null) {
	            log.error("Failed to retrieve scanner logs. Status Code: {}", responseResource.getStatusCode());
	            if (CollectionUtils.isNotEmpty(ossComponentIdList)) {
	            	updateAllComponentsWithError(prjId, ossComponentIdList, "Scanner Log API Response Error (" + responseResource.getStatusCode() + ")");
	            }
	        }
	        
	        Map<String, Object> scannerMap;
	        try {
	            scannerMap = mapper.readValue(responseResource.getBody().getInputStream(), new TypeReference<Map<String, Object>>() {});
	        } catch (Exception e) {
	            log.error("FL Scanner JSON parsing error: {}", e.getMessage());
	            updateAllComponentsWithError(prjId, ossComponentIdList, "Parsing Exception [JSON Error]");
	            return rtnMap;
	        }
	        
	        Map<String, Object> logsMap = (Map<String, Object>) scannerMap.get("logs");
	        Set<String> apiGridIds = new HashSet<>();
	        
	        if (MapUtils.isNotEmpty(logsMap)) {
	        	for (Object val : logsMap.values()) {
	                if (!(val instanceof Map)) {
	                	continue;
	                }
	                Map<String, Object> logEntry = (Map<String, Object>) val;
	                String gridId = String.valueOf(logEntry.getOrDefault("grid_id", ""));
	                String link = String.valueOf(logEntry.getOrDefault("link", ""));
	                Map<String, Object> callback = (Map<String, Object>) logEntry.get("callback_result");
	                
	                if (!isEmpty(gridId) && MapUtils.isNotEmpty(callback)) {
	                    apiGridIds.add(gridId);
	                    
	                    if (ossComponentIdList.contains(gridId)) {
	                    	callback.put("project_id", prjId);
	                    	callback.put("link", link);
	                    	callback.put("processor", processor);
	                    	callback.put("toSend", true);
	                        sendCallbackApi(callback);
	                    }
	                }
	            }
	        }
	        
	        for (String dbId : ossComponentIdList) {
	            if (!apiGridIds.contains(dbId)) {
	                handleSingleComponentError(prjId, dbId, "ID Mismatch or Missing in Logs");
	            }
	        }
	    } catch (Exception e) {
	        log.error("Parsing Exception occurred. Updating all IDs in list: {}", e.getMessage());
	        if (CollectionUtils.isNotEmpty(ossComponentIdList)) {
	        	updateAllComponentsWithError(prjId, ossComponentIdList, "Parsing Error [Exception]");
	        }
	    }
		
		return rtnMap;
	}

	private void sendCallbackApi(Map<String, Object> callback) {
		try {
	        String port = CommonFunction.getProperty("server.port");
	        String url = "http://127.0.0.1:" + port + "/api/v2/coReviewer/ossAnalysis/complete";
	        
	        HttpHeaders headers = new HttpHeaders();
	        headers.setContentType(MediaType.APPLICATION_JSON);
	        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(callback, headers);
	        internalApiRestTemplate.postForEntity(url, entity, Map.class);
	        
	        log.info("Successfully sent callback for gridId: {}", callback.get("grid_id"));
	    } catch (Exception e) {
	        log.error("Callback API Post Error: {}", e.getMessage());
	    }
	}

	private void updateAllComponentsWithError(String prjId, List<String> ossComponentIdList, String reason) {
		for (String componentId : ossComponentIdList) {
	        handleSingleComponentError(prjId, componentId, reason);
	    }
		log.info("Successfully updated error comments for {} component(s). Reason: {}", ossComponentIdList.size(), reason);
	}

	private void handleSingleComponentError(String prjId, String componentId, String reason) {
		String errorComment = "<li><b>Parsing Error</b><br/>reason : [Failed] " + reason + "<br/><br/></li>";
	    ossService.updateAnalysisComments(componentId, prjId, errorComment, "R");
	}

	@Override
	public String exportDependencyTreeToTxt(String prjId, List<ProjectIdentification> ossComponents) {
		if (ossComponents == null || ossComponents.isEmpty()) {
	        return "No Data";
	    }

	    Map<String, String> packageUrlToDeps = new HashMap<>(ossComponents.size());
	    Map<String, ProjectIdentification> componentMap = new HashMap<>(ossComponents.size());
	    
	    for (ProjectIdentification bean : ossComponents) {
	        String url = bean.getPackageUrl();
	        if (url != null && !url.isEmpty()) {
	            packageUrlToDeps.put(url, bean.getDependencies() != null ? bean.getDependencies() : "");
	            componentMap.put(url, bean);
	        }
	    }

	    String title = "=== ";
	    if (!isEmpty(prjId)) {
	    	title += " [PRJ-" + prjId + "] ";
	    }
	    title += "Project Dependency Tree Export ===";
	    
	    StringBuilder sb = new StringBuilder();
	    sb.append(title).append("\n");
	    sb.append("Generated at: ").append(new Date()).append("\n\n");

	    Set<Integer> visitedPathHashes = new HashSet<>();
	    for (ProjectIdentification bean : ossComponents) {
	        if (bean.getPackageUrl() != null && !bean.getPackageUrl().isEmpty() && bean.getComments() != null && bean.getComments().trim().contains("direct")) {
	            generateTxtRow(bean, 0, sb, packageUrlToDeps, componentMap, visitedPathHashes);
	        }
	    }

	    return sb.toString();
	}

	private void generateTxtRow(ProjectIdentification current, int level, StringBuilder sb, Map<String, String> packageUrlToDeps, Map<String, ProjectIdentification> componentMap, Set<Integer> visitedPathHashes) {
	    if (level >= 50) {
	        return;
	    }

	    for (int i = 0; i < level; i++) {
	        sb.append("    ");
	    }
	    
	    if (level > 0) {
	        sb.append("ㄴ ");
	    }
	    sb.append(current.getPackageUrl()).append("\n");

	    String depsString = packageUrlToDeps.getOrDefault(current.getPackageUrl(), "");
	    if (depsString == null || depsString.isEmpty()) {
	        return;
	    }

	    String[] childrenUrls = depsString.split(",");
	    for (String childUrl : childrenUrls) {
	        childUrl = childUrl.trim();
	        if (childUrl.isEmpty()) {
	            continue;
	        }

	        int edgeHash = (current.getPackageUrl() + childUrl).hashCode();
	        if (!visitedPathHashes.add(edgeHash)) {
	            continue;
	        }

	        ProjectIdentification childBean = componentMap.get(childUrl);
	        if (childBean != null) {
	            generateTxtRow(childBean, level + 1, sb, packageUrlToDeps, componentMap, visitedPathHashes);
	        } else {
	            for (int i = 0; i <= level; i++) {
	                sb.append("    ");
	            }
	            sb.append("ㄴ ").append(childUrl).append("\n");
	        }
	    }
	}

	@Override
	public List<String> getAllowedProjectReportExtensions() {
		List<String> fileExtList = new ArrayList<>();
		addAllowedProjectReportExtensions(fileExtList, "12");
		addAllowedProjectReportExtensions(fileExtList, "42");
		addAllowedProjectReportExtensions(fileExtList, "43");
		return fileExtList.stream().distinct().collect(Collectors.toList());
	}

	@Override
	public boolean isAllowedProjectReportFile(MultipartFile file) {
		if (file == null || file.isEmpty() || isEmpty(file.getOriginalFilename())) {
	        return false;
	    }

	    String fileName = file.getOriginalFilename();
	    int lastDotIndex = fileName.lastIndexOf(".");

	    if (lastDotIndex < 0 || lastDotIndex == fileName.length() - 1) {
	        return false;
	    }

	    String extension = fileName.substring(lastDotIndex + 1).trim().toLowerCase(Locale.ROOT);

	    // Common file extensions
	    List<String> commonExtensions = new ArrayList<>();
	    addAllowedProjectReportExtensions(commonExtensions, "12");

	    if (commonExtensions.contains(extension)) {
	        return true;
	    }

	    try {
	        byte[] fileBytes = file.getBytes();

	        // Check SPDX file
	        if (isSpdxFile(fileBytes, extension)) {
	            List<String> spdxExtensions = new ArrayList<>();
	            addAllowedProjectReportExtensions(spdxExtensions, "42");

	            return spdxExtensions.contains(extension);
	        }

	        // Check CycloneDX file
	        if (isCycloneDxFile(fileBytes, extension)) {
	            List<String> cyclonedxExtensions = new ArrayList<>();
	            addAllowedProjectReportExtensions(cyclonedxExtensions, "43");

	            return cyclonedxExtensions.contains(extension);
	        }

	        return false;
	    } catch (Exception e) {
	        log.warn("Failed to validate project report file: {}", fileName, e);
	        return false;
	    }
	}
	
	private boolean isSpdxFile(byte[] fileBytes, String extension) {
	    try {
	        String content = new String(fileBytes, StandardCharsets.UTF_8);

	        switch (extension) {
	            case "json":
	                JsonNode spdxJson = new ObjectMapper().readTree(content);
	                return spdxJson.has("spdxVersion") && spdxJson.has("SPDXID") && spdxJson.has("documentNamespace");

	            case "rdf":
	                Document spdxRdf = parseSecureXml(fileBytes);
	                return spdxRdf.getElementsByTagNameNS("http://spdx.org/rdf/terms#", "SpdxDocument").getLength() > 0;

	            case "tag":
	            case "spdx":
	                return isSpdxTagValue(content);

	            case "yaml":
	                return isSpdxYaml(content);

	            default:
	                return false;
	        }
	    } catch (Exception e) {
	        return false;
	    }
	}

	private Document parseSecureXml(byte[] fileBytes) throws Exception {
	    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();

	    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
	    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
	    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
	    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
	    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

	    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
	    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

	    factory.setXIncludeAware(false);
	    factory.setExpandEntityReferences(false);
	    factory.setNamespaceAware(true);

	    return factory.newDocumentBuilder().parse(new ByteArrayInputStream(fileBytes));
	}
	
	private boolean isCycloneDxFile(byte[] fileBytes, String extension) {
	    try {
	        switch (extension) {
	            case "json":
	                JsonNode cyclonedxJson = new ObjectMapper().readTree(new String(fileBytes, StandardCharsets.UTF_8));
	                
	                return "CycloneDX".equalsIgnoreCase(cyclonedxJson.path("bomFormat").asText()) && cyclonedxJson.has("specVersion") && cyclonedxJson.has("version");

	            case "xml":
	                Document cyclonedxXml = parseSecureXml(fileBytes);
	                Element root = cyclonedxXml.getDocumentElement();

	                return "bom".equals(root.getLocalName()) && root.getNamespaceURI() != null && root.getNamespaceURI().startsWith("http://cyclonedx.org/schema/bom/");

	            default:
	                return false;
	        }
	    } catch (Exception e) {
	        return false;
	    }
	}
	
	private boolean isSpdxTagValue(String content) {
	    return content.matches("(?is).*\\bSPDXVersion\\s*:\\s*SPDX-[0-9.]+.*") && content.matches("(?is).*\\bDocumentName\\s*:\\s*.+");
	}

	private boolean isSpdxYaml(String content) {
	    return content.matches("(?is).*\\bspdxVersion\\s*:\\s*SPDX-[0-9.]+.*") && content.matches("(?is).*\\bSPDXID\\s*:\\s*SPDXRef-[^\\s]+.*");
	}
	
	@Override
	public boolean isAllowedProjectReportExtension(String fileExtension) {
		if (isEmpty(fileExtension)) {
			return false;
		}
		return getAllowedProjectReportExtensions().contains(fileExtension.trim().toLowerCase(Locale.ROOT));
	}

	private void addAllowedProjectReportExtensions(List<String> fileExtList, String codeDetail) {
		String codeExp = CoCodeManager.getCodeExpString(CoConstDef.CD_FILE_ACCEPT, codeDetail);
		if (isEmpty(codeExp)) {
			return;
		}
		fileExtList.addAll(Arrays.stream(codeExp.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toList()));
	}

	@Override
	public Double selectMaxProjectVersion(String prjName) {
		return projectMapper.selectMaxProjectVersion(prjName);
	}

	@Override
	public List<OssComponents> filterMaxScoreWithoutVersion(List<OssComponents> list) {
		if (CollectionUtils.isEmpty(list)) {
	        return new ArrayList<>();
	    }

		// Group items without an ossVersion by ossName
	    Map<String, List<OssComponents>> groupWithoutVersion = list.stream().filter(vo -> isEmpty(vo.getOssVersion())).collect(Collectors.groupingBy(OssComponents::getOssName));
												            
	    // Set to store items that should be kept from the non-version group
	    Set<OssComponents> keepWithoutVersionSet = new HashSet<>();
		
	    for (Map.Entry<String, List<OssComponents>> entry : groupWithoutVersion.entrySet()) {
	        List<OssComponents> groupList = entry.getValue();
	        
	        // Case 1: If there is only one item, keep it as is (whether it's numeric or non-numeric)
	        if (groupList.size() == 1) {
	            keepWithoutVersionSet.add(groupList.get(0));
	            continue;
	        }

	        // Separate items into numeric (valid BigDecimal) and non-numeric
	        List<OssComponents> numericList = new ArrayList<>();
	        List<OssComponents> nonNumericList = new ArrayList<>();

	        for (OssComponents vo : groupList) {
	            if (CommonFunction.isBigDecimal(vo.getCvssScore())) {
	                numericList.add(vo);
	            } else {
	                nonNumericList.add(vo);
	            }
	        }

	        // Case 2: If there are numeric items, pick the one with the maximum cvssScore among them
	        if (!numericList.isEmpty()) {
	            OssComponents maxNumeric = numericList.stream().max(Comparator.comparing(vo -> new BigDecimal(vo.getCvssScore()))).orElse(null);
	            if (maxNumeric != null) {
	                keepWithoutVersionSet.add(maxNumeric);
	            }
	        } 
	        // Case 3: If only non-numeric items exist (and size > 1), keep only the first item
	        else if (!nonNumericList.isEmpty()) {
	            keepWithoutVersionSet.add(nonNumericList.get(0));
	        }
	    }

	    // 2. Iterate through the original list to preserve the initial order while filtering
	    return list.stream()
	            .filter(vo -> {
	                // Condition A: Keep items that have an ossVersion as they are
	                if (!isEmpty(vo.getOssVersion())) {
	                    return true;
	                }
	                
	                // Condition B: For items without an ossVersion, keep only if they are selected in the logic above
	                return keepWithoutVersionSet.contains(vo);
	            })
	            .collect(Collectors.toList());
	}

	@Override
	public boolean checkProjectPermission(String prjId, String loginUserName) {
		String currentUser = loginUserName;
		Project targetProject = !isEmpty(prjId) ? projectService.getProjectBasicInfo(prjId) : null;
		
		boolean isPermission = false;
		if (!isEmpty(prjId) && !isEmpty(currentUser)) {
			List<String> permissionCheckList = CommonFunction.checkUserPermissions("", new String[] {prjId}, "project");
			if (CollectionUtils.isNotEmpty(permissionCheckList)) {
				for (String userId : permissionCheckList) {
					if (userId != null && userId.equalsIgnoreCase(currentUser)) {
						isPermission = true;
						break;
					}
				}
			}
		}
		
		// Evaluate upload permission on the server using public flag, admin role, and project permission list
		boolean hasAccess = targetProject != null && (CommonFunction.isAdmin() || isPermission);
		return hasAccess;
	}

	@Override
	public List<String> checkProjectPermissionByFile(String fileSeq, String fileId) {
		return projectMapper.checkProjectPermissionByFile(fileSeq, fileId);
	}
}