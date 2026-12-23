/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.service.impl;

import static org.springframework.ldap.query.LdapQueryBuilder.query;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.jsonldjava.shaded.com.google.common.reflect.TypeToken;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ldap.core.AttributesMapper;
import org.springframework.ldap.core.LdapTemplate;
import org.springframework.ldap.core.support.LdapContextSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;
import oss.fosslight.CoTopComponent;
import oss.fosslight.api.dto.SecurityExportItemDto;
import oss.fosslight.common.CoCodeManager;
import oss.fosslight.common.CoConstDef;
import oss.fosslight.common.CommonFunction;
import oss.fosslight.common.ShellCommander;
import oss.fosslight.domain.*;
import oss.fosslight.repository.ApiFileMapper;
import oss.fosslight.repository.ApiOssMapper;
import oss.fosslight.repository.ApiProjectMapper;
import oss.fosslight.repository.ProjectMapper;
import oss.fosslight.service.ApiProjectService;
import oss.fosslight.service.CommentService;
import oss.fosslight.service.FileService;
import oss.fosslight.service.HistoryService;
import oss.fosslight.service.OssService;
import oss.fosslight.service.ProjectService;
import oss.fosslight.service.ApiVulnerabilityService;
import oss.fosslight.util.ExcelUtil;
import oss.fosslight.util.FileUtil;
import oss.fosslight.util.StringUtil;
import oss.fosslight.util.YamlUtil;
import oss.fosslight.validation.T2CoValidationResult;
import oss.fosslight.validation.custom.T2CoProjectValidator;

import javax.naming.NamingException;
import javax.naming.directory.Attributes;

@Service
@Slf4j
public class ApiProjectServiceImpl extends CoTopComponent implements ApiProjectService {
	private static final String KEY_ERROR_MESSAGE = "errorMessage";
	private static final String FILE_INFORMATION_NOT_FOUND_MESSAGE = "File information not found.";

	@Autowired ApiProjectMapper apiProjectMapper;
	@Autowired ProjectMapper projectMapper;
	@Autowired ApiFileMapper apiFileMapper;
	@Autowired FileService fileService;
	@Autowired ProjectService projectService;
	@Autowired OssService ossService;
	@Autowired CommentService commentService;
	@Autowired ApiOssMapper apiOssMapper;
	@Autowired ApiVulnerabilityService apiVulnerabilityService;
	@Autowired HistoryService historyService;
	
	@Autowired private SqlSessionFactory sqlSessionFactory;
	
	HashMap<String, HashMap<String, Object>> OSS_INFO_UPPER = new HashMap<>();
	HashMap<String, HashMap<String, Object>> OSS_INFO_BY_ID = new HashMap<>();
	HashMap<String, HashMap<String, Object>> LICENSE_INFO = new HashMap<>();
	HashMap<String, HashMap<String, Object>> LICENSE_INFO_UPPER = new HashMap<>();
	HashMap<String, HashMap<String, Object>> LICENSE_INFO_BY_ID = new HashMap<>();
	
	@Override
	public Map<String, Object> selectProjectList(Map<String, Object> paramMap){
		Map<String, Object> result = new HashMap<String, Object>();
		List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
		
		int projectCnt = apiProjectMapper.selectProjectTotalCount(paramMap);
		
		if (projectCnt > 0) {
			list = apiProjectMapper.selectProject(paramMap);
			
			for (Map<String, Object> map : list) {
				String status = (String) map.get("status");
				String statusRequestYn = String.valueOf(map.getOrDefault("statusRequestYn", ""));
				String identificationStatus = String.valueOf(map.getOrDefault("identificationStatus", ""));
				String verificationStatus = String.valueOf(map.getOrDefault("verificationStatus", ""));
				String distributionStatus = String.valueOf(map.getOrDefault("distributionStatus", ""));
				String nvdMaxScore = String.valueOf(map.getOrDefault("cvssScoreMax", "N/A"));
				
				if (isEmpty(identificationStatus)) {
					identificationStatus = "Progress";
				} else {
					identificationStatus = CoCodeManager.getCodeString(CoConstDef.CD_IDENTIFICATION_STATUS, identificationStatus);
				}
				if (identificationStatus.equalsIgnoreCase("Confirm")) {
					if (isEmpty(verificationStatus) && (!CoConstDef.CD_DTL_PROJECT_STATUS_COMPLETE.equals(status.toUpperCase()) && !CoConstDef.FLAG_YES.equals(statusRequestYn))) {
						verificationStatus = "Progress";
					} else {
						verificationStatus = CoCodeManager.getCodeString(CoConstDef.CD_IDENTIFICATION_STATUS, verificationStatus);
					}
				} else {
					verificationStatus = "";
				}
				if (verificationStatus.equalsIgnoreCase("Confirm")) {
					if (isEmpty(distributionStatus)) {
						distributionStatus = "Progress";
					} else {
						distributionStatus = CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTE_STATUS, distributionStatus);
					}
				} else {
					distributionStatus = "";
				}
				
				map.put("DISTRIBUTION_TYPE", CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTION_TYPE, (String) map.get("distributionType")));
				map.put("NETWORK_SERVICE", (String) map.get("networkService"));
				map.put("NOTICE", CoCodeManager.getCodeString(CoConstDef.CD_NOTICE_TYPE, (String) map.get("notice")));
				map.put("NOTICE_PLATFORM", CoCodeManager.getCodeString(CoConstDef.CD_PLATFORM_GENERATED, (String) map.get("noticePlatform")));
				map.put("PRIORITY", CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_PRIORITY, (String) map.get("priority")));
				map.put("STATUS",CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_STATUS, status));
				map.put("IDENTIFICATION_STATUS", identificationStatus);
				map.put("VERIFICATION_STATUS", verificationStatus);
				map.put("DISTRIBUTION_STATUS", distributionStatus);					
				map.put("VULNERABILITY_SCORE", nvdMaxScore);
				map.put("EDITORS", map.get("editors") == null ? "" : map.get("editors").toString());
			}
		}
		
		result.put("list", list);
		result.put("totalCount", projectCnt);
		
		return result;
	}

	// NOTE: This method needs to be removed when V1 API is fade out
	@Override
	public Map<String, Object> selectProjectList_V1(Map<String, Object> paramMap){
		Map<String, Object> result = new HashMap<String, Object>();
		List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();

		int projectCnt = apiProjectMapper.selectProjectTotalCount(paramMap);

		if (projectCnt > 0) {
			list = apiProjectMapper.selectProject_V1(paramMap);

			for (Map<String, Object> map : list) {
				String status = (String) map.get("status");
				String statusRequestYn = String.valueOf(map.getOrDefault("statusRequestYn", ""));
				String identificationStatus = String.valueOf(map.getOrDefault("identificationStatus", ""));
				String verificationStatus = String.valueOf(map.getOrDefault("verificationStatus", ""));
				String distributionStatus = String.valueOf(map.getOrDefault("distributionStatus", ""));
				String nvdMaxScore = String.valueOf(map.getOrDefault("cvssScoreMax", "N/A"));
				
				if (isEmpty(identificationStatus)) {
					identificationStatus = "Progress";
				} else {
					identificationStatus = CoCodeManager.getCodeString(CoConstDef.CD_IDENTIFICATION_STATUS, identificationStatus);
				}
				if (identificationStatus.equalsIgnoreCase("Confirm")) {
					if (isEmpty(verificationStatus) && (!CoConstDef.CD_DTL_PROJECT_STATUS_COMPLETE.equals(status.toUpperCase()) && !CoConstDef.FLAG_YES.equals(statusRequestYn))) {
						verificationStatus = "Progress";
					} else {
						verificationStatus = CoCodeManager.getCodeString(CoConstDef.CD_IDENTIFICATION_STATUS, verificationStatus);
					}
				} else {
					verificationStatus = "";
				}
				if (verificationStatus.equalsIgnoreCase("Confirm")) {
					if (isEmpty(distributionStatus)) {
						distributionStatus = "Progress";
					} else {
						distributionStatus = CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTE_STATUS, distributionStatus);
					}
				} else {
					distributionStatus = "";
				}

				map.put("DISTRIBUTION_TYPE", CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTION_TYPE, (String) map.get("distributionType")));
				map.put("NETWORK_SERVICE", (String) map.get("networkService"));
				map.put("NOTICE", CoCodeManager.getCodeString(CoConstDef.CD_NOTICE_TYPE, (String) map.get("notice")));
				map.put("NOTICE_PLATFORM", CoCodeManager.getCodeString(CoConstDef.CD_PLATFORM_GENERATED, (String) map.get("noticePlatform")));
				map.put("PRIORITY", CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_PRIORITY, (String) map.get("priority")));
				map.put("STATUS",CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_STATUS, status));
				map.put("IDENTIFICATION_STATUS", identificationStatus);
				map.put("VERIFICATION_STATUS", verificationStatus);
				map.put("DISTRIBUTION_STATUS", distributionStatus);
				map.put("VULNERABILITY_SCORE", nvdMaxScore);
//				map.put("MODEL_LIST", apiProjectMapper.selectModelList(prjId));
			}
		}

		result.put("content", list);
		result.put("record", projectCnt);

		return result;
	}

	@Override
	public boolean checkProjectAvailability(T2Users userInfo, String prjId, String needToUploadReport){
		Map<String, Object> paramMap = new HashMap<>();
		paramMap.put("userId", userInfo.getUserId());
		paramMap.put("loginUserName", userInfo.getUserName());
		paramMap.put("userRole", userRole(userInfo));
		paramMap.put("prjId", prjId);
//		paramMap.put("distributionType", projectType);
		paramMap.put("needToUploadReport", needToUploadReport);
//		paramMap.put("readOnly", CoConstDef.FLAG_NO);

		return apiProjectMapper.checkProjectExist(paramMap);
	}

	public boolean checkUserAvailableToEditProject(T2Users userInfo, String prjId){
		return checkProjectAvailability(userInfo, prjId, CoConstDef.FLAG_YES);
	}

	@Override
	public boolean checkUserHasProject(T2Users userInfo, String prjId){
		return checkProjectAvailability(userInfo, prjId, CoConstDef.FLAG_NO);
	}

	@Override
	public boolean checkUserAvailableToViewProject(T2Users userInfo, String prjId){
		Map<String, Object> paramMap = new HashMap<>();
		paramMap.put("userId", userInfo.getUserId());
		paramMap.put("userRole", userRole(userInfo));
		paramMap.put("prjId", prjId);

		return apiProjectMapper.checkProjectReadable(paramMap);
	}

	@SuppressWarnings("unchecked")
	@Override
	public boolean existProjectCnt(Map<String, Object> paramMap) {
		String ossReportFlag = (String) paramMap.get("ossReportFlag");
		List<String> prjIdList = (List<String>) paramMap.get("prjId");
		
		if (prjIdList != null) {
			if (isEmpty(ossReportFlag)) {
				ossReportFlag = CoConstDef.FLAG_NO;
				
				paramMap.put("ossReportFlag", ossReportFlag);
			}
			
			int records = apiProjectMapper.selectProjectCount(paramMap);
			
			return records == prjIdList.size() ? true : false;
		}
		
		return false;
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public boolean checkDistributionType(Map<String, Object> paramMap) {
		List<String> prjIdList = (List<String>) paramMap.get("prjId");
		
		int records = apiProjectMapper.checkDistributionType(paramMap);
		
		return records == prjIdList.size() ? true : false;
	}

	public Map<String, Object> getSheetOriginalData(UploadFile ufile, String readType, String[] sheet, boolean exactMatchFlag) {
		Map<String, Object> result = new HashMap<String, Object>();

		String errMsg = "";
		List<OssComponents> reportData = new ArrayList<OssComponents>();
		List<String> errMsgList = new ArrayList<>();
		Map<String, String> emptyErrMsg = new HashMap<>();
		try {
			if (!ExcelUtil.readReport(readType, true, sheet, ufile.getRegistSeq(), reportData, errMsgList, emptyErrMsg, exactMatchFlag)) {
				for (String s : errMsgList) { // error 처리
					if (isEmpty(s)) {
						continue;
					}

					if (!isEmpty(errMsg)) {
						errMsg += "<br/>";
					}

					errMsg += s;
				}
			}
			else {
				for (String s : errMsgList) {
					if (isEmpty(s)) {
						continue;
					}

					if (!isEmpty(errMsg)) {
						errMsg += "<br/>";
					}

					errMsg += s;
				}
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			errMsg = e.getMessage();
		}

		String emptyErrStr = (String) emptyErrMsg.get("emptyErrMsg");
		if (errMsg.isEmpty() && (emptyErrStr == null || emptyErrStr.isEmpty())) {
			result.put("reportData", reportData);
			result.put(KEY_ERROR_MESSAGE, errMsg);
			result.putAll(emptyErrMsg);
		} else {
			result.put(KEY_ERROR_MESSAGE, errMsg);
			result.putAll(emptyErrMsg);
		}

		return result;
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> getSheetData(UploadFile ufile, String prjId, String readType, String[] sheet, boolean exactMatchFlag) {
		Map<String, Object> result = new HashMap<String, Object>();
		
		String errMsg = "";
		List<OssComponents> reportData = new ArrayList<OssComponents>();
		List<String> errMsgList = new ArrayList<>();
		Map<String, String> emptyErrMsg = new HashMap<>();
		try {
			if (!ExcelUtil.readReport(readType, true, sheet, ufile.getRegistSeq(), reportData, errMsgList, emptyErrMsg, exactMatchFlag)) {
				for (String s : errMsgList) { // error 처리
					if (isEmpty(s)) {
						continue;
					}
					
					if (!isEmpty(errMsg)) {
						errMsg += "<br/>";
					}
					
					errMsg += s;
				}
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			errMsg = e.getMessage();
		}
		
		for (String s : errMsgList) {
			if (isEmpty(s)) {
				continue;
			}
			
			if (!isEmpty(errMsg)) {
				errMsg += "<br/>";
			}
			
			errMsg += s;
		}
		
		if (isEmpty(errMsg)) {
			 // Excel file Data를 duplicate Data에대해 merge하고 reset & Load 함.
			Map<String, Object> resultMap = CommonFunction.makeGridDataFromReport(null, null, null, reportData, ufile.getRegistSeq(), readType);
			List<ProjectIdentification> OssComponents = (List<ProjectIdentification>) resultMap.get("mainData");
			List<List<ProjectIdentification>> ossComponentsLicense = CommonFunction.setOssComponentLicense(OssComponents);
			
			Map<String, Object> remakeComponentsMap = CommonFunction.remakeMutiLicenseComponents(OssComponents, ossComponentsLicense);
		
			result.put("ossComponents", (List<ProjectIdentification>) remakeComponentsMap.get("mainList"));
			result.put("ossComponentLicense", (List<List<ProjectIdentification>>) remakeComponentsMap.get("subList"));
		} else {
			result.put(KEY_ERROR_MESSAGE, errMsg);
		}
		
		return result;
	}
	
	@SuppressWarnings({ "unchecked", "deprecation" })
	@Override
	public Map<String, Object> readAndroidBuildImage(UploadFile ossReportBean, UploadFile noticeHtmlBean, UploadFile resultTxtBean){
		Map<String, Object> result = new HashMap<String, Object>();
		String errMsg = "";
		List<OssComponents> reportData = new ArrayList<OssComponents>();
		String[] sheet = new String[1];
		List<String> errMsgList = new ArrayList<>();
		String ossReportfileId = ossReportBean.getRegistFileId();
		String resultFileId = "";
		Map<String, Object> checkHeaderSheetName = new HashMap<String, Object>();
		
		try {
			if (resultTxtBean != null) {
				resultFileId = resultTxtBean.getRegistFileId();
			}
			
			// 1) build image를 기준으로 oss data mapping (공통)
			if (!ExcelUtil.readAndroidBuildImage("BIN (Yocto)", true, sheet, ossReportfileId, resultFileId, reportData, errMsgList, checkHeaderSheetName)) {
				for (String s : errMsgList) { // error 처리
					if (isEmpty(s)) {
						continue;
					}
					
					if (!isEmpty(errMsg)) {
						errMsg += "<br/>";
					}
					
					errMsg += s;
				}
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
		
		for (String s : errMsgList) {
			if (isEmpty(s)) {
				continue;
			}
			
			if (!isEmpty(errMsg)) {
				errMsg += "<br/>";
			}
			
			errMsg += s;
		}
		
		if (isEmpty(errMsg)) {
			// result.text에 의해 변경된 내용이 있을 경우 사용자 표시
			// validator에서 session에 격납한다.
			String resultTextChangeHisStr = "";
			
			if (getSessionObject(CommonFunction.makeSessionKey(loginUserName(),
					CoConstDef.SESSION_KEY_ANDROID_CHANGED_RESULTTEXT, resultFileId)) != null) {
				resultTextChangeHisStr = (String) getSessionObject(CommonFunction.makeSessionKey(loginUserName(),
						CoConstDef.SESSION_KEY_ANDROID_CHANGED_RESULTTEXT, resultFileId));
			}
	
			// license name이 변경된 내용이 있을 경우 사용자 표시
			String licenseNameChangeHisStr = "";
			
			if (getSessionObject(CommonFunction.makeSessionKey(loginUserName(),
					CoConstDef.SESSION_KEY_UPLOAD_REPORT_CHANGEDLICENSE, ossReportfileId)) != null) {
				licenseNameChangeHisStr = (String) getSessionObject(CommonFunction.makeSessionKey(loginUserName(),
						CoConstDef.SESSION_KEY_UPLOAD_REPORT_CHANGEDLICENSE, ossReportfileId));
			}
	
			// notice html과 비교 분석
			Map<String, Object> noticeCheckResultMap = null;
			List<String> noticeBinaryList = null;
			List<String> versionChangedList = null;
			
			try {
	            String fullName = noticeHtmlBean.getFilePath() + "/" + noticeHtmlBean.getFileName();
	            
	            if ("xml".equalsIgnoreCase(FilenameUtils.getExtension(noticeHtmlBean.getFileName()))) {
	                noticeBinaryList = CommonFunction.getAndroidNoticeBinaryXmlList(fullName);
	            } else {
	                noticeBinaryList = CommonFunction.getAndroidNoticeBinaryList(FileUtils.readFileToString(new File(fullName)));
	            }
	            
	            Map<String, Object> convertObj = CommonFunction.convertToProjectIdentificationList(reportData, ossReportfileId);
				noticeCheckResultMap = projectService.applySrcAndroidModel((List<ProjectIdentification>)convertObj.get("resultList"), noticeBinaryList);
				
				if (convertObj.containsKey("versionChangeList")) {
					versionChangedList = (List<String>) convertObj.get("versionChangeList");
				}
			} catch (IOException ioe) {
				log.error(ioe.getMessage(), ioe);
			} catch (Exception e) {
				log.error(e.getMessage(), e);
			}
	
			// validation
			Map<String, Object> resultMap = CommonFunction.mergeGridAndReport(null, null,
					(List<ProjectIdentification>) noticeCheckResultMap.get("reportData"), "BINADROID");
			
			List<ProjectIdentification> OssComponents = (List<ProjectIdentification>) resultMap.get("mainData");
			List<List<ProjectIdentification>> ossComponentsLicense = CommonFunction.setOssComponentLicense(OssComponents);
			
			String systemChangeHisStr = "";
			
			if (!isEmpty(resultTextChangeHisStr)) {
				systemChangeHisStr = resultTextChangeHisStr;
			}
			
			if (!isEmpty(licenseNameChangeHisStr)) {
				if (!isEmpty(systemChangeHisStr)) {
					systemChangeHisStr += "<br><br>";
				}
				
				systemChangeHisStr += licenseNameChangeHisStr;
			}
			
			if (versionChangedList != null) {
				String versionChangedStr = "<b>The following open source version below has been changed to a registered version</b><br><br>";
				
				for (String s : versionChangedList) {
					versionChangedStr += "<br>" + s;
				}
				
				putSessionObject(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.SESSION_KEY_OSS_VERSION_CHANGED, ossReportfileId), versionChangedStr);
				
				if (!isEmpty(systemChangeHisStr)) {
					systemChangeHisStr += "<br><br>";
				}
				
				systemChangeHisStr += versionChangedStr;
			}
			
			result.put("ossComponents", OssComponents);
			result.put("ossComponentLicense", ossComponentsLicense);
			result.put("systemChangeHisStr", systemChangeHisStr);
		}  else {
			result.put(KEY_ERROR_MESSAGE, errMsg);
		}
		
		return result;
	}
	
	@Override
	public int getCreateProjectCnt(String userId) {
		return apiProjectMapper.getCreateProjectCnt(userId);
	}
	
	@Transactional
	@Override
	public Map<String, Object> createProject(Map<String, Object> paramMap){
		Map<String, Object> result = new HashMap<String, Object>();
		int duplicateCnt = apiProjectMapper.checkProject(paramMap);
		
		if (duplicateCnt == 0) {
			apiProjectMapper.createProject(paramMap);
			
			result.put("prjId", (String) paramMap.get("prjId").toString());
			
			OssNotice noticeParam = new OssNotice();
			noticeParam.setPrjId((String) paramMap.get("prjId").toString());
			noticeParam.setNoticeType((String) paramMap.getOrDefault("noticeType", CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL));
			noticeParam.setNoticeTypeEtc((String) paramMap.getOrDefault("noticeTypeEtc", ""));
			
			projectMapper.makeOssNotice(noticeParam);
		}
		
		return result;
	}
	
	@Transactional
	@Override
	public int updateProjectBasicInfo(Map<String, Object> paramMap){
		return apiProjectMapper.updateProjectBasicInfo(paramMap);
	}

	@Transactional
	@Override
	public int updateProjectBasicInfoAndNotice(Map<String, Object> updateParamMap, Map<String, Object> noticeParamMap) {
		int updatedCount = apiProjectMapper.updateProjectBasicInfo(updateParamMap);
		if (updatedCount > 0 && noticeParamMap != null) {
			apiProjectMapper.makeOssNotice(noticeParamMap);
		}

		return updatedCount;
	}

	@Transactional
	@Override
	public int makeOssNotice(Map<String, Object> paramMap){
		return apiProjectMapper.makeOssNotice(paramMap);
	}
	
	@SuppressWarnings("unchecked")
	@Override
	public List<Map<String, Object>> getBomList(String prjId){
		ProjectIdentification identification = new ProjectIdentification();
		identification.setReferenceId(prjId);
		identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
		identification.setMerge("N");
		
		Map<String, Object> map = projectService.getIdentificationGridList(identification, true);
		
		T2CoProjectValidator pv = new T2CoProjectValidator();
		map.replace("rows", projectService.setMergeGridData((List<ProjectIdentification>) map.get("rows")));
		pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_BOM_MERGE);
		pv.setAppendix("bomList", (List<ProjectIdentification>) map.get("rows"));
		T2CoValidationResult vr = pv.validate(new HashMap<>());
		map.replace("rows", CommonFunction.identificationSortByValidInfo((List<ProjectIdentification>) map.get("rows"), vr.getValidMessageMap(), vr.getDiffMessageMap(), vr.getInfoMessageMap(), false, true));
		
		List<ProjectIdentification> bomList = (List<ProjectIdentification>) map.get("rows");
		List<Map<String, Object>> gridDataList = new ArrayList<>();
		
		for (ProjectIdentification gridData : bomList) {
			Map<String, Object> gridMap = new HashMap<>();
			gridMap.put("ossName", avoidNull(gridData.getOssName()));
			gridMap.put("ossVersion", avoidNull(gridData.getOssVersion()));
			gridMap.put("licenseType", avoidNull(gridData.getLicenseType()));
			gridMap.put("licenseName", avoidNull(gridData.getLicenseName()));
			gridDataList.add(gridMap);
		}
		
		return gridDataList;
	}
	
	@Override
	public List<Map<String, Object>> setMergeGridData(List<Map<String, Object>> list) {
		List<Map<String, Object>> tempData = new ArrayList<Map<String, Object>>();
		List<Map<String, Object>> resultGridData = new ArrayList<Map<String, Object>>();
		String groupColumn = "";
		boolean ossNameEmptyFlag = false;
		
		for (Map<String, Object> li : list) {
			String ossName = (String) li.get("ossName");
			String ossVersion = (String) li.get("ossVersion");
			String licenseType = (String) li.get("licenseType");
			
			if (isEmpty(groupColumn)) {
				groupColumn = ossName + "-" + ossVersion;
			}
			
			if ("-".equals(groupColumn)) {
				if ("NA".equals(licenseType)) {
					ossNameEmptyFlag = true;
				}
			}
			
			if (groupColumn.equals(ossName + "-" + ossVersion) // 같은 groupColumn이면 데이터를 쌓음
					&& !("-".equals(ossName) 
					&& !"NA".equals(licenseType))
					&& !ossNameEmptyFlag) { // 단, OSS Name: - 이면서, License Type: Proprietary이 아닌 경우 Row를 합치지 않음.
				tempData.add(li);
			} else { // 다른 grouping
				setMergeData(tempData, resultGridData);
				groupColumn = ossName + "-" + ossVersion;
				tempData.clear();
				tempData.add(li);
			}
			
			ossNameEmptyFlag = false;
		}
		
		setMergeData(tempData, resultGridData); // bom data의 loop가 끝났지만 tempData에 값이 있다면 해당 값도 merge를 함.
		
		return resultGridData;
	}
	
	@SuppressWarnings("unchecked")
	public static void setMergeData(List<Map<String, Object>> tempData, List<Map<String, Object>> resultGridData){
		if (tempData.size() > 0) {
			Collections.sort(tempData, new Comparator<Map<String, Object>>() {
				@Override
			    public int compare(Map<String, Object> o1, Map<String, Object> o2) {
			        return Integer.compare(((String) o1.get("licenseName")).length(), ((String) o2.get("licenseName")).length());
			    }
			});
			
			Map<String, Object> rtnBean = null;
			for (Map<String, Object> temp : tempData) {
				if (rtnBean == null) {
					rtnBean = temp;
					
					continue;
				}
				
				String tempLicenseName = (String) temp.get("licenseName");
				String rtnLicenseName = (String) rtnBean.get("licenseName");
				String key = (String) temp.get("ossName") + "-" + (String) temp.get("licenseType");
				
				if ("--NA".equals(key)) {
					if (!rtnLicenseName.contains(tempLicenseName)) {
						resultGridData.add(rtnBean);
						rtnBean = temp;
						
						continue;
					}
				}
				
				// 동일한 oss name과 version일 경우 license 정보를 중복제거하여 merge 함.
				for (String tempStr : tempLicenseName.split(",")) {
					boolean equalFlag = false;
					
					for (String rtnStr : rtnLicenseName.split(",")) {
						if (rtnStr.equals(tempStr)) {
							equalFlag = true;
							
							break;
						}
					}
					
					if (!equalFlag) {
						rtnBean.replace("licenseName", rtnLicenseName + "," + tempStr);
					}
				}
				
				if (temp.containsKey("ossComponentsLicenseList") && rtnBean.containsKey("ossComponentsLicenseList")) {
					List<Map<String, Object>> rtnComponentLicenseList = new ArrayList<Map<String, Object>>();
					List<Map<String, Object>> tempOssComponentsLicenseList = (List<Map<String, Object>>) temp.get("ossComponentsLicenseList");
					List<Map<String, Object>> rtnOssComponentsLicenseList = (List<Map<String, Object>>) rtnBean.get("ossComponentsLicenseList");
					
					if (tempOssComponentsLicenseList != null) {
						for (Map<String, Object> list : tempOssComponentsLicenseList) {
							int equalsItemList = (int) rtnOssComponentsLicenseList
																.stream()
																.filter(e -> ((String) list.get("licenseName")).equals((String) e.get("licenseName"))) // 동일한 licenseName을 filter
																.collect(Collectors.toList()) // return을 list로변환
																.size(); // 해당 list의 size
							
							if (equalsItemList == 0) {
								rtnComponentLicenseList.add(list);
							}
						}
						
						rtnOssComponentsLicenseList.addAll(rtnComponentLicenseList);
					}
				}
			}
			
			resultGridData.add(rtnBean);
		}
	}
	
	public Map<String, Object> selectVerificationCheck(String prjId){
		return apiProjectMapper.selectVerificationCheck(prjId);
	}
	
	public boolean updatePackageFile(Map<String, Object> paramMap) {
		return apiProjectMapper.updatePackageFile(paramMap) > 0;
	}

	// Json Format: Yaml Format + Vulnerability
	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> getBomExportJson(String prjId) {
		// Get Yaml Format
		String type = CoConstDef.CD_DTL_COMPONENT_ID_BOM;
		Project project = new Project();
		project.setPrjId(prjId);
		
		Project prjInfo = projectService.getProjectDetail(project);
		if (prjInfo != null && CoConstDef.FLAG_YES.equals(avoidNull(prjInfo.getAndroidFlag()))) {
			type = CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM;
		}

		String dataStr = toJson(project);
		Type projectType = new TypeToken<Project>(){}.getType();
		Project projectBean = (Project) fromJson(dataStr, projectType);

		ProjectIdentification _param = new ProjectIdentification();
		_param.setReferenceDiv(type);
		_param.setReferenceId(projectBean.getPrjId());
		_param.setMerge(CoConstDef.FLAG_NO);

		Map<String, Object> map = projectService.getIdentificationGridList(_param, true);
		List<ProjectIdentification> list = (List<ProjectIdentification>) map.get("rows");

		List<Vulnerability> securityDataList = projectMapper.selectMaxScoreSecurityListForProject(_param);
		Map<String, Vulnerability> securityDataMap = new HashMap<>();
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
		}
		
		LinkedHashMap<String, List<Map<String, Object>>> resultYamlFormat = YamlUtil.checkYamlFormat(projectService.setMergeGridData(list), type);

		Map<String, Object> resultMap = new HashMap<String, Object>();

		// Integrate Yaml Format, Vulnerability
		for (String resultYamlFormatKey: resultYamlFormat.keySet()){
			List<Map<String, Object>> yamlFormatList = resultYamlFormat.get(resultYamlFormatKey);
			for (Map<String, Object> yamlFormatMap: yamlFormatList) {
				if (isEmpty(resultYamlFormatKey) || "-".equals(resultYamlFormatKey)) {
			        continue;
			    }
				String key = (resultYamlFormatKey + "_" + avoidNull(String.valueOf(yamlFormatMap.get("version")))).toUpperCase();
				if (securityDataMap.containsKey(key)) {
					Vulnerability vuln = securityDataMap.get(key);
					yamlFormatMap.put("Vulnerability", vuln.getCvssScore());
				}
			}
			resultMap.put(resultYamlFormatKey, yamlFormatList);
		}

		return resultMap;
	}

	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> getPrjSecurityExportJson(String prjId, String tabName) {
		Map<String, Object> resultMap = new LinkedHashMap<>();

		Project project = new Project();
		project.setPrjId(prjId);

		Map<String, Object> securityData = projectService.getSecurityGridList(project);
		List<OssComponents> needToResolveList = securityData.containsKey("totalList")
				? (List<OssComponents>) securityData.get("totalList")
				: new ArrayList<>();
		List<OssComponents> fullDiscoveredList = securityData.containsKey("fullDiscoveredList")
				? (List<OssComponents>) securityData.get("fullDiscoveredList")
				: new ArrayList<>();
		List<SecurityExportItemDto> needToResolveItems = toSecurityExportItems(needToResolveList);
		List<SecurityExportItemDto> fullDiscoveredItems = toSecurityExportItems(fullDiscoveredList);

		String normalizedTabName = isEmpty(tabName) ? "all" : tabName.trim();

		if (CollectionUtils.isNotEmpty(needToResolveList)) {
			boolean allFixed = needToResolveList.stream().allMatch(item -> "Fixed".equalsIgnoreCase(item.getVulnerabilityResolution()));
			if (!allFixed) {
				resultMap.put("securityStatus","VULNERABLE");
			} else {
				resultMap.put("securityStatus","MODERATED");
			}
		} else if (CollectionUtils.isNotEmpty(fullDiscoveredList)) {
			resultMap.put("securityStatus","MODERATED");
		} else {
			resultMap.put("securityStatus","SAFE");
		}

		if ("needToResolve".equalsIgnoreCase(normalizedTabName)) {
			resultMap.put("needToResolve", needToResolveItems);
		} else if ("fullDiscovered".equalsIgnoreCase(normalizedTabName)) {
			resultMap.put("fullDiscovered", fullDiscoveredItems);
		} else {
			resultMap.put("needToResolve", needToResolveItems);
			resultMap.put("fullDiscovered", fullDiscoveredItems);
		}

		return resultMap;
	}

	private List<SecurityExportItemDto> toSecurityExportItems(List<OssComponents> items) {
		if (CollectionUtils.isEmpty(items)) {
			return new ArrayList<>();
		}
		return projectService.filterMaxScoreWithoutVersion(items).stream()
				.map(SecurityExportItemDto::from)
				.collect(Collectors.toList());
	}
	
	private String generateNormalizedKey(Map<String, Object> bean) {
		String rawLicense = bean.get("licenseName") != null ? String.valueOf(bean.getOrDefault("licenseName", "")) : "";
	    String sortedLicense = getLicenseNameSort(rawLicense.trim());
	    String cleanLicense = sortedLicense.replaceAll("\\s+", "");
	    return String.valueOf(bean.getOrDefault("ossName", "")) + "||" + String.valueOf(bean.getOrDefault("ossVersion", "")) + "||" + cleanLicense;
	}
	
	@Override
	public Map<String, Object> getBomCompare(List<Map<String, Object>> beforeBomList, List<Map<String, Object>> afterBomList){
		Map<String, Object> resultMap = new HashMap<String, Object>();
		Map<String, Object> addList = new HashMap<String, Object>();
		Map<String, Object> deleteList = new HashMap<String, Object>();
		Map<String, Object> changeList = new HashMap<String, Object>();
		
		List<Map<String, Object>> filteredBeforeBomList = beforeBomList.stream()
																		.filter(bf -> afterBomList.stream()
																						.noneMatch(af -> {
																							String bfKey = generateNormalizedKey(bf);
																							String afKey = generateNormalizedKey(af);
																							return bfKey.equalsIgnoreCase(afKey);
																						})
																		).collect(Collectors.toList());
		
//		filteredBeforeBomList = filteredBeforeBomList.stream().filter(e -> !isEmpty((String) e.get("ossName")) && !((String) e.get("ossName")).equals("-")).collect(Collectors.toList());
//		List<String> filteredBeforeOssNameList = filteredBeforeBomList.stream().map(e -> (String) e.get("ossName")).collect(Collectors.toList());
		
		List<Map<String, Object>> filteredAfterBomList = afterBomList.stream()
																		.filter(af-> beforeBomList.stream()
																				.noneMatch(bf -> {
																					String afKey = generateNormalizedKey(af);
																					String bfKey = generateNormalizedKey(bf);
																		            return afKey.equalsIgnoreCase(bfKey);
																			})
																		).collect(Collectors.toList());
		
//		filteredAfterBomList = filteredAfterBomList.stream().filter(e -> !isEmpty((String) e.get("ossName")) && !((String) e.get("ossName")).equals("-")).collect(Collectors.toList());
//		List<String> filteredAfterOssNameList = filteredAfterBomList.stream().map(e -> (String) e.get("ossName")).collect(Collectors.toList());
		
		// status > add
		for (Map<String, Object> after : filteredAfterBomList) {
			String ossName = (String) after.get("ossName");
			int addTargetCnt = filteredBeforeBomList.stream().filter(before -> (String.valueOf(before.get("ossName"))).equals(ossName)).collect(Collectors.toList()).size();
			
			if (addTargetCnt == 0) {
				String afterlicense = String.valueOf(after.getOrDefault("licenseName", ""));
				String[] splitLicenseNm = Arrays.stream(afterlicense.split(",")).map(String::trim).toArray(String[]::new);
				Arrays.sort(splitLicenseNm);
				
				Map<String, Object> addMap = new LinkedHashMap<String, Object>();
				addMap.put("name", (String) after.get("ossName"));
				addMap.put("version", avoidNull((String) after.get("ossVersion"), ""));
				addMap.put("license", Arrays.asList(splitLicenseNm));
				addList.put(getCompareKey(after), addMap);
			}
		}
		
		// status > delete
		for (Map<String, Object> before : filteredBeforeBomList) {
			String ossName = (String) before.get("ossName");
			int delTargetCnt = filteredAfterBomList.stream().filter(after -> (String.valueOf(after.get("ossName"))).equals(ossName)).collect(Collectors.toList()).size();
			
			if (delTargetCnt == 0) {
				String beforelicense = String.valueOf(before.getOrDefault("licenseName", ""));
				String[] splitLicenseNm = Arrays.stream(beforelicense.split(",")).map(String::trim).toArray(String[]::new);
				Arrays.sort(splitLicenseNm);
				
				Map<String, Object> deleteMap = new LinkedHashMap<String, Object>();
				deleteMap.put("name", ossName);
				deleteMap.put("version", avoidNull((String) before.get("ossVersion"), ""));
				deleteMap.put("license", Arrays.asList(splitLicenseNm));
				deleteList.put(getCompareKey(before), deleteMap);
			}
		}
		
		// status > change
		if (!filteredBeforeBomList.isEmpty() && !filteredAfterBomList.isEmpty()) {
			List<Map<String, Object>> deduplicatedBeforeBomList = new ArrayList<>();
			List<Map<String, Object>> deduplicatedAfterBomList = new ArrayList<>();
			
			boolean firstFlag = true;
			boolean deduplicateFlag = false;
			
			for (Map<String, Object> filteredBeforeBom : filteredBeforeBomList) {
				String ossName = (String) filteredBeforeBom.get("ossName");
				String ossVersion = (String) filteredBeforeBom.get("ossVersion");
				String licenseName = (String) filteredBeforeBom.get("licenseName");
				String[] splitLicenseNm = Arrays.stream(licenseName.split(",")).map(String::trim).toArray(String[]::new);
				Arrays.sort(splitLicenseNm);
				
				if (firstFlag) {
					List<Map<String, Object>> addBeforeBomList = new ArrayList<>();
					Map<String, Object> addBeforeBom = new LinkedHashMap<>();
					Map<String, Object> addBeforeBom2 = new HashMap<>();
					
					addBeforeBom.put("version", ossVersion);
					addBeforeBom.put("license", Arrays.asList(splitLicenseNm));
					addBeforeBomList.add(addBeforeBom);
					addBeforeBom2.put(ossName, addBeforeBomList);
					deduplicatedBeforeBomList.add(addBeforeBom2);
					
					firstFlag = false;
				} else {
					for (Map<String, Object> deduplicatedBeforeBom : deduplicatedBeforeBomList) {
						if (deduplicatedBeforeBom.containsKey(ossName)) {
							@SuppressWarnings("unchecked")
							List<Map<String, Object>> orgValues = (List<Map<String, Object>>) deduplicatedBeforeBom.get(ossName);
							
							Map<String, Object> addBeforeBom = new LinkedHashMap<>();
							addBeforeBom.put("version", ossVersion);
							addBeforeBom.put("license", Arrays.asList(splitLicenseNm));
							orgValues.add(addBeforeBom);
							deduplicatedBeforeBom.replace(ossName, orgValues);
							deduplicateFlag = true;
						}
					}
					
					if (!deduplicateFlag) {
						List<Map<String, Object>> addBeforeBomList = new ArrayList<>();
						Map<String, Object> addBeforeBom = new LinkedHashMap<>();
						Map<String, Object> addBeforeBom2 = new HashMap<>();
						addBeforeBom.put("version", ossVersion);
						addBeforeBom.put("license", splitLicenseNm);
						addBeforeBomList.add(addBeforeBom);
						addBeforeBom2.put(ossName, addBeforeBomList);
						deduplicatedBeforeBomList.add(addBeforeBom2);
					}
					
					deduplicateFlag = false;
				}
			}
			
			for (Map<String, Object> filteredAfterBom : filteredAfterBomList) {
				String ossName = (String) filteredAfterBom.get("ossName");
				String ossVersion = (String) filteredAfterBom.get("ossVersion");
				String licenseName = (String) filteredAfterBom.get("licenseName");
				String[] splitLicenseNm = Arrays.stream(licenseName.split(",")).map(String::trim).toArray(String[]::new);
				Arrays.sort(splitLicenseNm);
				
				if (firstFlag) {
					List<Map<String, Object>> addAfterBomList = new ArrayList<>();
					Map<String, Object> addAfterBom = new LinkedHashMap<>();
					Map<String, Object> addAfterBom2 = new HashMap<>();
					
					addAfterBom.put("version", ossVersion);
					addAfterBom.put("license", Arrays.asList(splitLicenseNm));
					addAfterBomList.add(addAfterBom);
					addAfterBom2.put(ossName, addAfterBomList);
					deduplicatedAfterBomList.add(addAfterBom2);
					
					firstFlag = false;
				} else {
					for (Map<String, Object> deduplicatedAfterBom : deduplicatedAfterBomList) {
						if (deduplicatedAfterBom.containsKey(ossName)) {
							@SuppressWarnings("unchecked")
							List<Map<String, Object>> orgValues = (List<Map<String, Object>>) deduplicatedAfterBom.get(ossName);
							
							Map<String, Object> addBeforeBom = new LinkedHashMap<>();
							addBeforeBom.put("version", ossVersion);
							addBeforeBom.put("license", Arrays.asList(splitLicenseNm));
							orgValues.add(addBeforeBom);
							deduplicatedAfterBom.replace(ossName, orgValues);
							deduplicateFlag = true;
						} 
					}
					
					if (!deduplicateFlag) {
						List<Map<String, Object>> addAfterBomList = new ArrayList<>();
						Map<String, Object> addAfterBom = new LinkedHashMap<>();
						Map<String, Object> addAfterBom2 = new HashMap<>();
						addAfterBom.put("version", ossVersion);
						addAfterBom.put("license", Arrays.asList(splitLicenseNm));
						addAfterBomList.add(addAfterBom);
						addAfterBom2.put(ossName, addAfterBomList);
						deduplicatedAfterBomList.add(addAfterBom2);
					}
					
					deduplicateFlag = false;
				}
			}
			
			for (Map<String, Object> deduplicatedBeforeBom : deduplicatedBeforeBomList) {
				for (String beforeKey : deduplicatedBeforeBom.keySet()) {
					for (Map<String, Object> deduplicatedAfterBom : deduplicatedAfterBomList) {
						for (String afterKey : deduplicatedAfterBom.keySet()) {
							if (beforeKey.equalsIgnoreCase(afterKey)) {
								Map<String, Object> changeMap = new LinkedHashMap<String, Object>();
								
								changeMap.put("name", afterKey);
								changeMap.put("prev", deduplicatedBeforeBom.get(beforeKey));
								changeMap.put("now", deduplicatedAfterBom.get(afterKey));
								
								changeList.put(afterKey, changeMap);
								break;
							}
						}
					}
				}
			}
		}
		
		// add, delete, change가 값이없으면 완전일치한 project로 판단. 
		resultMap.put("add", 	addList.values());
		resultMap.put("delete", deleteList.values());
		resultMap.put("change", changeList.values());
		
		return resultMap;
	}
	
	private String getLicenseNameSort(String licenseName) {
		if (isEmpty(licenseName)) {
	        return "";
	    }
		String[] splitLicenseNm = Arrays.stream(licenseName.split(",")).map(String::trim).toArray(String[]::new);
		Arrays.sort(splitLicenseNm);
		return String.join(", ", splitLicenseNm);
	}
	
	@Override
	public Map<String, Object> selectModelList(Map<String, Object> paramMap){
		Map<String, Object> result = new HashMap<String, Object>();
		List<Map<String, Object>> list = apiProjectMapper.selectProject(paramMap);
		List<Map<String, Object>> contents = new ArrayList<Map<String, Object>>();
		
		for (Map<String, Object> map : list) {
			Map<String, Object> modelMap = new HashMap<String, Object>();
			String prjId = (String) map.get("prjId").toString();
			String distributionName = (String) map.get("distributionName");
			List<Map<String, Object>> modelList = apiProjectMapper.selectModelList(prjId);
			
			modelMap.put("prjId", prjId);
			modelMap.put("modelList", modelList);
			modelMap.put("distributionName", distributionName);
			contents.add(modelMap);
		}
		
		result.put("records", list.size());
		result.put("contents", contents);
		
		return result;
	}
	
	private String getCompareKey(Map<String, Object> paramMap) {
		return (((String) paramMap.get("ossName")) + "|" + avoidNull((String) paramMap.get("ossVersion"), "") + "|" + (String) paramMap.get("licenseName")).toLowerCase();
	}

	@Override
	public List<Map<String, Object>> getVerifyOssList(Map<String, Object> project) {
		List<Map<String, Object>> verifyFilePathList = apiProjectMapper.selectVerifyOssList(project);
		
		if (verifyFilePathList != null && !verifyFilePathList.isEmpty() && verifyFilePathList.get(0) == null) {
			verifyFilePathList = new ArrayList<>();
		}
		
		return verifyFilePathList;
	}

	@Override
	public List<Map<String, Object>> serMergeGridData(List<Map<String, Object>> gridData) {
		List<Map<String, Object>> tempData = new ArrayList<Map<String, Object>>();
		List<Map<String, Object>> resultGridData = new ArrayList<Map<String, Object>>();
		boolean ossNameEmptyFlag = false;
		String groupColumn = "";

		final Comparator<Map<String, Object>> comp = Comparator.comparing((Map<String, Object> o) -> o.get("ossName")+"|"+ o.get("ossVersion"));
		gridData = gridData.stream().sorted(comp).collect(Collectors.toList());
		
		for (Map<String, Object> info : gridData) {
			String ossName = (String) info.get("ossName");
			String ossVersion = (String) info.get("ossVersion");
			String licenseType = (String) info.get("licenseType");
			
			if (isEmpty(groupColumn)) {
				groupColumn = ossName + "-" + ossVersion;
			}
			
			if ("-".equals(groupColumn)) {
				if ("NA".equals(licenseType)) {
					ossNameEmptyFlag = true;
				}
			}
			if (groupColumn.equals(ossName + "-" + ossVersion) // 같은 groupColumn이면 데이터를 쌓음
					&& !("-".equals(ossName) 
					&& !"NA".equals(licenseType))
					&& !ossNameEmptyFlag) { // 단, OSS Name: - 이면서, License Type: Proprietary이 아닌 경우 Row를 합치지 않음.
				tempData.add(info);
			} else { // 다른 grouping
				setVerifyMergeData(tempData, resultGridData);
				groupColumn = ossName + "-" + ossVersion;
				tempData.clear();
				tempData.add(info);
			}
			
			ossNameEmptyFlag = false;
		}
		
		setVerifyMergeData(tempData, resultGridData);
		
		return resultGridData;
	}

	private void setVerifyMergeData(List<Map<String, Object>> tempData, List<Map<String, Object>> resultGridData) {
		if (tempData.size() > 0) {
			Collections.sort(tempData, new Comparator<Map<String, Object>>() {
				@Override
				public int compare(Map<String, Object> o1, Map<String, Object> o2) {
					if (((String) o1.get("licenseName")).length() >= ((String) o2.get("licenseName")).length()) {
						return 1;
					}else {
						return -1;
					}
				}
			});
			
			Map<String, Object> rtnBean = null;
			
			for (Map<String, Object> temp : tempData) {
				if (rtnBean == null) {
					rtnBean = temp;
					
					continue;
				}
				
				String ossName = (String) temp.get("ossName");
				String licenseType = (String) temp.get("licenseType");
				String licenseNameTemp = (String) temp.get("licenseName");
				String licenseNameBean = (String) rtnBean.get("licenseName");
				
				String key = ossName + "-" + licenseType;
				
				if ("--NA".equals(key)) {
					if (!licenseNameBean.contains(licenseNameTemp)) {
						resultGridData.add(rtnBean);
						rtnBean = temp;
						
						continue;
					}
				}
				
				for (String licenseName : licenseNameTemp.split(",")) {
					boolean equalFlag = false;
					
					for (String rtnLicenseName : licenseNameBean.split(",")) {
						if (rtnLicenseName.equals(licenseName)) {
							equalFlag = true;
							
							break;
						}
					}
					
					if (!equalFlag) {
						rtnBean.put("licenseName", licenseNameBean + "," + licenseName);
					}
				}
			}
			
			resultGridData.add(rtnBean);
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	public String setClearFiles(Map<String, Object> map) {
		String deleteComment = "";
		String uploadComment = "";
		String prjId = (String) map.get("prjId");
		List<String> fileSeqs =	(List<String>)map.get("fileSeqs");
		List<Map<String, Object>> uploadFileInfos = new ArrayList<>();
		File file = null;
		
		Map<String, Object> prjParam = new HashMap<String, Object>();
		prjParam.put("prjId", prjId);
		ArrayList<String> newPackagingFileIdList = new ArrayList<String>();
		newPackagingFileIdList.add(fileSeqs.size() > 0 ? fileSeqs.get(0) : null);
		newPackagingFileIdList.add(fileSeqs.size() > 1 ? fileSeqs.get(1) : null);
		newPackagingFileIdList.add(fileSeqs.size() > 2 ? fileSeqs.get(2) : null);
		prjParam.put("packageFileId", newPackagingFileIdList.get(0));
		prjParam.put("packageFileId2", newPackagingFileIdList.get(1));
		prjParam.put("packageFileId3", newPackagingFileIdList.get(2));
		
		for (String fileSeq : fileSeqs){
			Map<String, Object> paramT2File = new HashMap<>();
			
			paramT2File.put("fileSeq", fileSeq);
			uploadFileInfos.add(apiFileMapper.getFileInfo(paramT2File));
		}
						
		String publicUrl = appEnv.getProperty("upload.path", "/upload");
		String packagingUrl = appEnv.getProperty("packaging.path", "/upload/packaging") + "/" + prjId;
		List<Map<String, Object>> result = apiFileMapper.selectPackagingFileInfo(prjId); // verify한 file을 select함.

		if (result.size() > 0){
			for (Map<String, Object> res : result){
				String rtnFilePath = (String) res.get("logiPath");
				String rtnFileName = (String) res.get("logiNm");
				String rtnFileSeq = Integer.toString((int) res.get("fileSeq"));
				
				if (publicUrl.equals(rtnFilePath)){
					// select한 filePath가 upload Dir 일 경우 해당 파일만 삭제함.
					file = new File(rtnFilePath + "/" + rtnFileName);
					
					int reuseCnt = apiFileMapper.getPackgingReuseCnt(rtnFileName);
					
					if (reuseCnt == 0){
						Map<String, Object> delFile = new HashMap<>();
						delFile.put("fileSeq", rtnFileSeq);
						delFile.put("gubn", "A");
						int returnSuccess = apiFileMapper.updateFileDelYnKessan(delFile);
						
						if (returnSuccess > 0) {
							if (file.delete()){
								log.debug(rtnFilePath + "/" + rtnFileName + " is delete success.");
							} else {
								log.debug(rtnFilePath + "/" + rtnFileName + " is delete failed.");
							}
						}
					}
				}
			}
			
			deleteFiles(packagingUrl, uploadFileInfos, prjId); // 'upload/packaging/#{prjId}' 의 Directory가 있는지 체크 후 삭제 처리함.( 현재등록한 file을 제외한 나머지를 삭세처리 )
		} else {
			deleteFiles(packagingUrl, uploadFileInfos, prjId); // verify 한 file이 없을경우 packagingUrl도 같이 검사하여 delete를 함.
		}
		
		// packaging File comment
		try {
			Project project = projectMapper.selectProjectMaster(prjId);
			ArrayList<String> origPackagingFileIdList = new ArrayList<String>();
			if (!isEmpty(project.getPackageFileId())) origPackagingFileIdList.add(project.getPackageFileId());
			if (!isEmpty(project.getPackageFileId2())) origPackagingFileIdList.add(project.getPackageFileId2());
			if (!isEmpty(project.getPackageFileId3())) origPackagingFileIdList.add(project.getPackageFileId3());
						
			int idx = 0;
			
			for (String fileId : origPackagingFileIdList){
				Map<String, Object> fileInfo = new HashMap<>();
				
				if (!isEmpty(fileId) && !fileId.equals(newPackagingFileIdList.get(idx))){
					//fileInfo.setFileSeq(fileId);
					fileInfo = apiFileMapper.selectFileInfo(fileId);
					deleteComment += "Packaging file, "+ (String) fileInfo.get("origNm") +", was deleted by "+loginUserName()+". <br>";
				}
				
				if (!isEmpty(newPackagingFileIdList.get(idx)) && !newPackagingFileIdList.get(idx).equals(fileId)){
					//fileInfo.setFileSeq(newPackagingFileIdList.get(idx));
					fileInfo = apiFileMapper.selectFileInfo(newPackagingFileIdList.get(idx));
					oss.fosslight.domain.File resultFile = (oss.fosslight.domain.File) apiProjectMapper.selectVerificationFile(newPackagingFileIdList.get(idx));
					
					if (CoConstDef.FLAG_YES.equals(resultFile.getReuseFlag())){
						uploadComment += "Packaging file, "+ (String) fileInfo.get("origNm")+", was loaded from Project ID: "+resultFile.getRefPrjId()+" by "+loginUserName()+". <br>";
					} else {
						uploadComment += "Packaging file, "+ (String) fileInfo.get("origNm")+", was uploaded by "+loginUserName()+". <br>";
					}
				}
				
				idx++;
			}
		} catch (Exception e) {
			log.error(e.getMessage());
		}		
		
		apiProjectMapper.updatePackagingReuseMap(prjParam);
		
		return deleteComment + uploadComment;
	}

	private void deleteFiles(String url, List<Map<String, Object>> uploadFileInfos, String prjId) {
		File file = new File(url);
		ArrayList<String> LogiNms = new ArrayList<String>();
		ArrayList<String> reuseNms = new ArrayList<String>();
		
		for (Map<String, Object> uploadFileInfo : uploadFileInfos){
			LogiNms.add((String) uploadFileInfo.get("logiNm"));
		}
		
		// 현재 proejct Packaging File 중 재사용중인 packaging File 이 있다면 제거 불가
		List<Map<String, Object>> reusePackaging = apiFileMapper.getReusePackagingInfo();
		
		for (Map<String, Object> reuse : reusePackaging){
			reuseNms.add((String) reuse.get("logiNm"));
		}
		
		if (file.exists()){
			for (File f : file.listFiles()){
				String fileNm = f.getName();
				
				if (!LogiNms.contains(fileNm)){
					Map<String, Object> delFile = new HashMap<String, Object>();
					delFile.put("logiPath", url);
					delFile.put("logiNm", f.getName());
					
					int returnSuccess = apiFileMapper.updateReuseChkFileDelYnByFilePathNm(delFile);
					
					if (returnSuccess > 0 && !reuseNms.contains(fileNm)){
						if (f.delete()){
							log.debug(url + "/" + f.getName() + " is delete success.");
						}else{
							log.debug(url + "/" + f.getName() + " is delete failed.");
						}
					}
				}
			}
		}
		
		// 재사용을 했었던 file중 다른 project에서도 재사용을 하지 않은 file 있는지 확인하고 재사용을 안한다면 file 삭제 / 추후 reuse하는 다른 project에서도 reuseFlag가 N이 되면 지우는 case이므로 log는 남기지 않음.
		List<Map<String, Object>> reusePackagingFileList = apiFileMapper.getPackgingReuseCntToList(prjId);
		
		for (Map<String, Object> reusePackagingFile : reusePackagingFileList){ // reuseCnt가 0인 값만 불러오고 삭제처리 후 hidden flag를 Y로 변경 그리고 재검색시 조회 불가상태로 만듦.
			File reuseFile = new File((String) reusePackagingFile.get("logiPath"));
			
			if (reuseFile.exists()){
				for (File f : reuseFile.listFiles()){
					if (((String) reusePackagingFile.get("logiNm")).equals(f.getName())){
						Map<String, Object> delFile = new HashMap<>();
						delFile.put("logiPath", reusePackagingFile.get("logiPath"));
						delFile.put("logiNm", f.getName());
						int returnSuccess = apiFileMapper.updateFileDelYnByFilePathNm(delFile);
						String[] refPrjIds = ((String) reusePackagingFile.get("logiPath")).split("/");
						
						String refPrjId = refPrjIds[refPrjIds.length-1];
						String logiPath = (String) reusePackagingFile.get("logiPath");
						String logiNm = f.getName();
						
						apiFileMapper.setReusePackagingFileHidden(refPrjId, logiPath, logiNm);
						
						if (returnSuccess > 0){
							if (f.delete()){
								log.debug(url + "/" + f.getName() + " is delete success.");
							}else{
								log.debug(url + "/" + f.getName() + " is delete failed.");
							}
						}
					}
				}
			}
		}
	}

	@Override
	public boolean getChangedPackageFile(String prjId, List<String> fileSeqs) {
		String packageFileId = fileSeqs.get(0);
		String packageFileId2 = fileSeqs.size() > 1 ? fileSeqs.get(1) : null;
		String packageFileId3 = fileSeqs.size() > 2 ? fileSeqs.get(2) : null;
		
		int result = apiProjectMapper.checkPackagingFileId(prjId, packageFileId, packageFileId2, packageFileId3);
		
		if (result > 0){
			return false;
		}else{
			return true;
		}
	}

	@SuppressWarnings("unchecked")
	@Override
	public Map<String, Object> processVerification(Map<String, Object> map, Map<String, Object> file, Map<String, Object> project) {
		String VERIFY_HOME_PATH = CommonFunction.emptyCheckProperty("verify.home.path", "/verify");
		String VERIFY_BIN_PATH = CommonFunction.emptyCheckProperty("verify.bin.path", "/verify");
		String VERIFY_PATH_OUTPUT = CommonFunction.emptyCheckProperty("verify.output.path", "/verify/output");
		String VERIFY_PATH_DECOMP = CommonFunction.emptyCheckProperty("verify.decompress.path", "/verify/decompression");
				
		HashMap<String, Object> resMap = new HashMap<>();
		String resCd = "00";
		String resMsg = "";
		
		log.info("[API] VERIFY START PROJECT ID : " + (String)map.get("prjId"));
		
		int allFileCount = 0;
		String[] result	=	null;
		String readmePath =	"";
		String exceptFileContent = "";
		String prjId =	(String)map.get("prjId");
		String fileSeq =	(String)map.get("fileSeq");
		int packagingFileIdx = (int)map.get("packagingFileIdx");
		List<String> fileSeqs =	(List<String>)map.get("fileSeqs");
		String filePath =	"";
		List<String> gridFilePaths =	(List<String>)map.get("gridFilePaths");
		List<String> gridComponentIds =	(List<String>)map.get("gridComponentIds");
		boolean isChangedPackageFile = (boolean)map.get("isChangedPackageFile");
		String packagingComment = (String)map.get("packagingComment");
		
		List<String> checkExceptionWordsList = CoCodeManager.getCodeNames(CoConstDef.CD_VERIFY_EXCEPTION_WORDS);
		List<String> checkExceptionIgnoreWorksList = CoCodeManager.getCodeNames(CoConstDef.CD_VERIFY_IGNORE_WORDS);
		
		Project prjInfo = null;
		boolean doUpdate = true;
		
		try {
			// 프로젝트 정보 취득 (verification status 에 따라 DB update 여부를 결정
			{
				prjInfo = getProjectBasicInfo(prjId);
				
				if (prjInfo != null && CoConstDef.CD_DTL_IDENTIFICATION_STATUS_CONFIRM.equals(prjInfo.getVerificationStatus())) {
					doUpdate = false;
				}
			}
			
			File chk_list_file = new File(VERIFY_PATH_OUTPUT+"/"+prjId+"/verify_chk_list_"+packagingFileIdx);
			
			if (!chk_list_file.exists()) {
				isChangedPackageFile = true;
			}
			
			file.put("fileSeq" ,fileSeq);
			file = apiFileMapper.getFileInfo(file);
			filePath = (String) file.get("logiPath") + "/" + (String) file.get("logiNm");
			
			log.debug("[API] VERIFY TARGET FILE : " + filePath);
			
			if (packagingFileIdx == 1 && isChangedPackageFile) {
				ShellCommander.shellCommandWaitFor(new String[]{"/bin/bash", "-c", "find " + VERIFY_PATH_OUTPUT + " -maxdepth 1 -name "+prjId+" -type d -exec rm -rf {} \\;"});
			}
			
			String exceptionWordsPatten = "proprietary\\|commercial";
			if (checkExceptionWordsList != null && !checkExceptionWordsList.isEmpty()) {
				exceptionWordsPatten = "";
				
				for (String s : checkExceptionWordsList) {
					if (!isEmpty(exceptionWordsPatten)) {
						exceptionWordsPatten += "\\|";
					}
					
					exceptionWordsPatten += s;
				}
			}
			
			log.info("[API] VERIFY prjName : " + prjInfo.getPrjName());
			log.info("[API] VERIFY OrigNm : " + file.get("origNm"));
			String projectNm = avoidNull(prjInfo.getPrjName()).replace(" ", "@@");
			
			if (!isEmpty(prjInfo.getPrjVersion())) {
				projectNm +="_"+prjInfo.getPrjVersion().replace(" ", "@@");
			}
			
			projectNm +="_"+Integer.toString(packagingFileIdx)+"("+((String) file.get("origNm")).replace(" ", "@@")+")";
			
			String commandStr = VERIFY_BIN_PATH+"/verify "+filePath+" "+prjId+" "+exceptionWordsPatten+" "+projectNm+" "+packagingFileIdx+" "+VERIFY_HOME_PATH;
			log.info("[API] VERIFY COMMAND : " + commandStr);

			log.info("[API] VERIFY START : " + prjId);
			
			if (isChangedPackageFile){ // packageFile을 변경하지 않고 다시 verify할 경우 아래 shellCommander는 중복 동작 하지 않음.
				ShellCommander.shellCommandWaitFor(commandStr);
			}
			
			log.info("[API] VERIFY END : " + prjId);
			
			//STEP 2 : Verify 진행후 특정 위치의 파일리스트 출력
			//STEP 3 : 결과 문자열 리스트값을 배열로 변환 		
			String chk_list_file_path = null;
			
			if (packagingFileIdx == 1) {
				chk_list_file_path = VERIFY_PATH_OUTPUT+"/"+prjId+"/verify_chk_list_1";
			} else {
				chk_list_file_path = VERIFY_PATH_OUTPUT+"/"+prjId+"/verify_chk_list";
			}
			
			String verify_chk_list = CommonFunction.getStringFromFile(chk_list_file_path).replaceAll(VERIFY_PATH_DECOMP +"/"+ prjId + "/", "");
			log.info("[API] VERIFY Read verify_chk_list END : " + prjId);
			
			result = verify_chk_list.split(System.lineSeparator());
			allFileCount = StringUtils.countMatches(verify_chk_list, "*");
			
			// 압축 해제한 디렉토리를 포함하여 상호비교 하기 위해 제외할 디렉토리 명 추출
			// 두번째 디렉토리 까지 치환할 문자열 추출
			
			log.debug("[API] file.getOrigNm() : " + file.get("origNm"));
			log.debug("[API] file.getExt() : " + file.get("ext"));
			
			String tempFileOrgName = (String) file.get("origNm");
			String tempFileOrgExt = (String) file.get("ext");
			
			log.debug("[API] lastIndexOf(file.getExt()) : " + tempFileOrgName.lastIndexOf(tempFileOrgExt));
			
			String rePath = FilenameUtils.removeExtension(tempFileOrgName);
			
			log.debug("[API] rePath : " + rePath);
			
			if (rePath.indexOf(".tar") > -1){
				rePath = rePath.substring(0, rePath.lastIndexOf(".tar"));
			}
			
			String decompressionDirName = "/" + rePath;
			
			String packageFileName = rePath;
			String decompressionRootPath = "";
			
			// 사용자 입력과 packaging 파일의 디렉토리 정보 비교를 위해
			// 분석 결과를 격납 (dir or file n	ame : count)
			Map<String, Integer> deCompResultMap = new HashMap<>();
			List<String> readmePathList = new ArrayList<String>();
			if (result != null) {
				boolean isFirst = true;
				
				for (String s : result) {
					if (!isEmpty(s) && !(s.contains("(") && s.contains(")"))) {
						// packaging file name의 경우 Path로 인식하지 못하도록 처리함.

						boolean isFile = s.endsWith("*");
						s = s.replace(VERIFY_PATH_DECOMP +"/" + prjId + "/", "");
						s = s.replaceAll("//", "/");
						
						if (s.startsWith("/")) {
							s = s.substring(1);
						}
						
						if (s.endsWith("*")) {
							s = s.substring(0, s.length()-1);
						}
						
						if (s.endsWith("/")) {
							s = s.substring(0, s.length() -1);
						}
						
						if (isFirst) {
							// 첫번째 path를 압축을 푼 처번째 dir로 사용
							decompressionRootPath = s;
							
							isFirst = false;
						}
						
						int cnt = 0;
						
						//파일 path인 경우, 상위 dir의 파일 count를 +1 한다.
						if (isFile){
							String _dir = s;
							
							if (s.toUpperCase().indexOf("README") > -1) {
								readmePathList.add(s);
							}
							
							if (s.indexOf("/") > -1) {
								_dir = s.substring(0, s.lastIndexOf("/"));
							}
							
							if (deCompResultMap.containsKey(_dir)) {
								cnt = deCompResultMap.get(_dir);
							}
							
							cnt++;
							
							deCompResultMap.put(_dir, cnt);
						}
						
						deCompResultMap.put(s, 0);
					}
				}
			}
			
			List<String> paths = sortByValue(deCompResultMap);
			
			for (String path : paths){
				if (deCompResultMap.get(path) != null){
					deCompResultMap = setAddFileCount(deCompResultMap, path, (int)deCompResultMap.get(path));
				}
			}
			
			// 결과 file path에 대해서 4가지 허용 패턴으로 검사한다.
			Map<String, Integer> checkResultMap = new HashMap<>();
			List<String> pathCheckList1 = new ArrayList<>();
			List<String> pathCheckList2 = new ArrayList<>();
			List<String> pathCheckList3 = new ArrayList<>();
			List<String> pathCheckList4 = new ArrayList<>();
			
			List<String> pathCheckList11 = new ArrayList<>();
			List<String> pathCheckList21 = new ArrayList<>();
			List<String> pathCheckList31 = new ArrayList<>();
			List<String> pathCheckList41 = new ArrayList<>();
			
			List<String> pathCheckList12 = new ArrayList<>();
			List<String> pathCheckList22 = new ArrayList<>();
			List<String> pathCheckList32 = new ArrayList<>();
			List<String> pathCheckList42 = new ArrayList<>();
			
			List<String> pathCheckList13 = new ArrayList<>();
			List<String> pathCheckList23 = new ArrayList<>();
			List<String> pathCheckList33 = new ArrayList<>();
			List<String> pathCheckList43 = new ArrayList<>();
			
			List<String> pathCheckList14 = new ArrayList<>();
			List<String> pathCheckList24 = new ArrayList<>();
			List<String> pathCheckList34 = new ArrayList<>();
			List<String> pathCheckList44 = new ArrayList<>();
			
			List<String> pathCheckList15 = new ArrayList<>();
			List<String> pathCheckList25 = new ArrayList<>();
			List<String> pathCheckList35 = new ArrayList<>();
			List<String> pathCheckList45 = new ArrayList<>();

			List<String> pathCheckList16 = new ArrayList<>();
			List<String> pathCheckList26 = new ArrayList<>();
			List<String> pathCheckList36 = new ArrayList<>();
			List<String> pathCheckList46 = new ArrayList<>();
			
			for (String path : deCompResultMap.keySet()) {
				pathCheckList1.add(path);
				pathCheckList2.add("/" + path);
				pathCheckList3.add(path + "/");
				pathCheckList4.add("/"+path + "/");

				String replaceFilePath = path.substring(0, path.endsWith("*") ? path.length()-1 : path.length());
				
				if (replaceFilePath.startsWith("/")) {
					replaceFilePath = replaceFilePath.substring(1);
				}
				
				if (replaceFilePath.endsWith("/")) {
					replaceFilePath = replaceFilePath.substring(0, replaceFilePath.length()-1);
				}
				
				pathCheckList11.add(replaceFilePath);
				pathCheckList21.add("/" + replaceFilePath);
				pathCheckList31.add(replaceFilePath + "/");
				pathCheckList41.add("/"+replaceFilePath + "/");
				
				String addRootDir = decompressionDirName + "/" + path;
				
				if (addRootDir.startsWith("/")) {
					addRootDir = addRootDir.substring(1);
				}
				
				if (addRootDir.endsWith("/")) {
					addRootDir = addRootDir.substring(0, addRootDir.length()-1);
				}
				
				pathCheckList12.add(addRootDir);
				pathCheckList22.add("/" + addRootDir);
				pathCheckList32.add(addRootDir + "/");
				pathCheckList42.add("/"+addRootDir + "/");
				
				String addRootDirReplaceFilePath = decompressionDirName + "/" + path.substring(0, path.endsWith("*") ? path.length()-1 : path.length());
				
				if (addRootDirReplaceFilePath.startsWith("/")) {
					addRootDirReplaceFilePath = addRootDirReplaceFilePath.substring(1);
				}
				
				if (addRootDirReplaceFilePath.endsWith("/")) {
					addRootDirReplaceFilePath = addRootDirReplaceFilePath.substring(0, addRootDirReplaceFilePath.length());
				}
				
				pathCheckList13.add(addRootDirReplaceFilePath);
				pathCheckList23.add("/" + addRootDirReplaceFilePath);
				pathCheckList33.add(addRootDirReplaceFilePath + "/");
				pathCheckList43.add("/"+addRootDirReplaceFilePath + "/");

				String replaceRootDir = path.replaceFirst(packageFileName, "").replaceAll("//", "/");
				if (replaceRootDir.startsWith("/")) {
					replaceRootDir = replaceRootDir.substring(1);
				}
				
				if (replaceRootDir.endsWith("/")) {
					replaceRootDir = replaceRootDir.substring(0, replaceRootDir.length()-1);
				}
				
				pathCheckList14.add(replaceRootDir);
				pathCheckList24.add("/" + replaceRootDir);
				pathCheckList34.add(replaceRootDir + "/");
				pathCheckList44.add("/"+replaceRootDir + "/");
				
				String replaceRootDirReplaceFilePath = replaceRootDir;
				
				if (replaceRootDirReplaceFilePath.endsWith("*")) {
					replaceRootDirReplaceFilePath = replaceRootDirReplaceFilePath.substring(0, replaceRootDirReplaceFilePath.length()-1);
				}
				
				if (replaceRootDirReplaceFilePath.endsWith("/")) {
					replaceRootDirReplaceFilePath = replaceRootDirReplaceFilePath.substring(0, replaceRootDirReplaceFilePath.length()-1);
				}
				
				pathCheckList15.add(replaceRootDirReplaceFilePath);
				pathCheckList25.add("/" + replaceRootDirReplaceFilePath);
				pathCheckList35.add(replaceRootDirReplaceFilePath + "/");
				pathCheckList45.add("/"+replaceRootDirReplaceFilePath + "/");
				
				String replaceDecomFileRootDir = path.replaceFirst(decompressionRootPath, "").replaceAll("//", "/");
				
				if (replaceDecomFileRootDir.startsWith("/")) {
					replaceDecomFileRootDir = replaceDecomFileRootDir.substring(1);
				}
				
				if (replaceDecomFileRootDir.endsWith("/")) {
					replaceDecomFileRootDir = replaceDecomFileRootDir.substring(0, replaceDecomFileRootDir.length()-1);
				}
				
				pathCheckList16.add(replaceDecomFileRootDir);
				pathCheckList26.add("/" + replaceDecomFileRootDir);
				pathCheckList36.add(replaceDecomFileRootDir + "/");
				pathCheckList46.add("/"+replaceDecomFileRootDir + "/");
			}
			
			// 통합 Map 에 모든 허용 패턴을 저장
			int idx = 0;
			
			for (String s : pathCheckList1) {
				checkResultMap.put(s, deCompResultMap.containsKey(s) ? deCompResultMap.get(s) : 0);
				checkResultMap.put(pathCheckList2.get(idx), deCompResultMap.containsKey(pathCheckList2.get(idx)) ? deCompResultMap.get(pathCheckList2.get(idx)) : 0);
				checkResultMap.put(pathCheckList3.get(idx), deCompResultMap.containsKey(pathCheckList3.get(idx)) ? deCompResultMap.get(pathCheckList3.get(idx)) : 0);
				checkResultMap.put(pathCheckList4.get(idx), deCompResultMap.containsKey(pathCheckList4.get(idx)) ? deCompResultMap.get(pathCheckList4.get(idx)) : 0);

				checkResultMap.put(pathCheckList11.get(idx), deCompResultMap.containsKey(pathCheckList11.get(idx)) ? deCompResultMap.get(pathCheckList11.get(idx)) : 0);
				checkResultMap.put(pathCheckList21.get(idx), deCompResultMap.containsKey(pathCheckList21.get(idx)) ? deCompResultMap.get(pathCheckList21.get(idx)) : 0);
				checkResultMap.put(pathCheckList31.get(idx), deCompResultMap.containsKey(pathCheckList31.get(idx)) ? deCompResultMap.get(pathCheckList31.get(idx)) : 0);
				checkResultMap.put(pathCheckList41.get(idx), deCompResultMap.containsKey(pathCheckList41.get(idx)) ? deCompResultMap.get(pathCheckList41.get(idx)) : 0);

				checkResultMap.put(pathCheckList12.get(idx), deCompResultMap.containsKey(pathCheckList12.get(idx)) ? deCompResultMap.get(pathCheckList12.get(idx)) : 0);
				checkResultMap.put(pathCheckList22.get(idx), deCompResultMap.containsKey(pathCheckList22.get(idx)) ? deCompResultMap.get(pathCheckList22.get(idx)) : 0);
				checkResultMap.put(pathCheckList32.get(idx), deCompResultMap.containsKey(pathCheckList32.get(idx)) ? deCompResultMap.get(pathCheckList32.get(idx)) : 0);
				checkResultMap.put(pathCheckList42.get(idx), deCompResultMap.containsKey(pathCheckList42.get(idx)) ? deCompResultMap.get(pathCheckList42.get(idx)) : 0);

				checkResultMap.put(pathCheckList13.get(idx), deCompResultMap.containsKey(pathCheckList13.get(idx)) ? deCompResultMap.get(pathCheckList13.get(idx)) : 0);
				checkResultMap.put(pathCheckList23.get(idx), deCompResultMap.containsKey(pathCheckList23.get(idx)) ? deCompResultMap.get(pathCheckList23.get(idx)) : 0);
				checkResultMap.put(pathCheckList33.get(idx), deCompResultMap.containsKey(pathCheckList33.get(idx)) ? deCompResultMap.get(pathCheckList33.get(idx)) : 0);
				checkResultMap.put(pathCheckList43.get(idx), deCompResultMap.containsKey(pathCheckList43.get(idx)) ? deCompResultMap.get(pathCheckList43.get(idx)) : 0);

				checkResultMap.put(pathCheckList14.get(idx), deCompResultMap.containsKey(pathCheckList14.get(idx)) ? deCompResultMap.get(pathCheckList14.get(idx)) : 0);
				checkResultMap.put(pathCheckList24.get(idx), deCompResultMap.containsKey(pathCheckList24.get(idx)) ? deCompResultMap.get(pathCheckList24.get(idx)) : 0);
				checkResultMap.put(pathCheckList34.get(idx), deCompResultMap.containsKey(pathCheckList34.get(idx)) ? deCompResultMap.get(pathCheckList34.get(idx)) : 0);
				checkResultMap.put(pathCheckList44.get(idx), deCompResultMap.containsKey(pathCheckList44.get(idx)) ? deCompResultMap.get(pathCheckList44.get(idx)) : 0);

				checkResultMap.put(pathCheckList15.get(idx), deCompResultMap.containsKey(pathCheckList15.get(idx)) ? deCompResultMap.get(pathCheckList15.get(idx)) : 0);
				checkResultMap.put(pathCheckList25.get(idx), deCompResultMap.containsKey(pathCheckList25.get(idx)) ? deCompResultMap.get(pathCheckList25.get(idx)) : 0);
				checkResultMap.put(pathCheckList35.get(idx), deCompResultMap.containsKey(pathCheckList35.get(idx)) ? deCompResultMap.get(pathCheckList35.get(idx)) : 0);
				checkResultMap.put(pathCheckList45.get(idx), deCompResultMap.containsKey(pathCheckList45.get(idx)) ? deCompResultMap.get(pathCheckList45.get(idx)) : 0);
				
				String _tmp = addDecompressionRootPath(decompressionRootPath, deCompResultMap.containsKey(pathCheckList16.get(idx)), pathCheckList16.get(idx));
				checkResultMap.put(pathCheckList16.get(idx), deCompResultMap.containsKey(_tmp) ? deCompResultMap.get(_tmp) : 0);
				_tmp = addDecompressionRootPath(decompressionRootPath, deCompResultMap.containsKey(pathCheckList26.get(idx)), pathCheckList26.get(idx));
				checkResultMap.put(pathCheckList26.get(idx), deCompResultMap.containsKey(_tmp) ? deCompResultMap.get(_tmp) : 0);
				_tmp = addDecompressionRootPath(decompressionRootPath, deCompResultMap.containsKey(pathCheckList36.get(idx)), pathCheckList36.get(idx));
				checkResultMap.put(pathCheckList36.get(idx), deCompResultMap.containsKey(_tmp) ? deCompResultMap.get(_tmp) : 0);
				_tmp = addDecompressionRootPath(decompressionRootPath, deCompResultMap.containsKey(pathCheckList46.get(idx)), pathCheckList46.get(idx));
				checkResultMap.put(pathCheckList46.get(idx), deCompResultMap.containsKey(_tmp) ? deCompResultMap.get(_tmp) : 0);
				
				idx ++;
			}

			
			int gridIdx = 0;
			ArrayList<String> gValidIdxlist = new ArrayList<>();
			HashMap<String,Object> gFileCountMap = new HashMap<>();
			boolean separatorErrFlag = false;
			
			log.info("[API] VERIFY Path Check START -----------------");
			
			for (String gridPath : gridFilePaths){
				if (!separatorErrFlag) {
					separatorErrFlag = gridPath.contains("\\") ? true : false;
				}
				
				//사용자가 * 입력했을때
				if (!gridPath.trim().equals("/*") && !gridPath.trim().equals("/")){
					if (gridPath.endsWith("*")) {
						gridPath = gridPath.substring(0, gridPath.length()-1);
					}
					if (gridPath.startsWith(".")) {
						gridPath = gridPath.substring(1, gridPath.length());
					}
					// 앞뒤 path구분 제거
					if (gridPath.endsWith("/")) {
						gridPath = gridPath.substring(0, gridPath.length()-1);
					}
					if (gridPath.startsWith("/")) {
						gridPath = gridPath.substring(1);
					}
					
					int gFileCount = 0;
					
					/*
					 * SUB_STEP 1. verify 결과 배열을 받아온 grid filepath와 비교하여 실제로 그 path가 존재하는지 확인후 
					 * 존재하지 않을 경우 grid index 저장 
					 */
					boolean resultFlag = false;
					
					if (checkResultMap.containsKey(gridPath)) {
						resultFlag = true;
						gFileCount = checkResultMap.get(gridPath);
					}
					
					if (!resultFlag) {//path가 존재하지않을 때
						gValidIdxlist.add(gridComponentIds.get(gridIdx));
					} else {//path가 존재할 때
						// file을 직접 비교하는 경우 count되지 않기 때문에, 1로 고정
						// resultFlag == true 인경우는 존재하기 해당 path or file 대상이 존재한다는 의미이기 때문에 0이 될 수 없다.
						if (gFileCount == 0) {
							gFileCount = 1;
						}
						gFileCountMap.put(gridComponentIds.get(gridIdx), Integer.toString(gFileCount));
					}
				} else {
					gFileCountMap.put(gridComponentIds.get(gridIdx), Integer.toString(allFileCount));
				}
				
				gridIdx++;
			}
			
			log.info("[API] VERIFY Path Check END -----------------");
			
			//STEP 4 : README 파일 존재 유무 확인(README 여러개 일경우도 생각해야함 ---차후)
			
			// depth가 낮은 readme 파일을 구하기 위해 sort
			if (packagingFileIdx == 1){ // packageFile에서 readMe File은 첫번째 file에서만 찾음.
//				List<String> sortList = new ArrayList<>(deCompResultMap.keySet());
				Collections.sort(readmePathList, new Comparator<String>() {

					@Override
					public int compare(String arg1, String arg2) {
						if (arg1.split("\\/").length > arg2.split("\\/").length) {
							return 1;
						} else if (arg1.split("\\/").length < arg2.split("\\/").length) {
							return -1;
						} else {
							return arg1.compareTo(arg2);
						}
					};
				});
				
//				String lastReadmeFilePath = "";
				for (String r : readmePathList) {
					String _upperPath = avoidNull(r).toUpperCase();
					
					if (_upperPath.endsWith("/")) {
						continue;
					}
					
//					String _currentReadmeFilePath = _upperPath.indexOf("/") < 0 ? _upperPath : _upperPath.substring(0,_upperPath.lastIndexOf("/"));
//					
//					if (!lastReadmeFilePath.equals(_currentReadmeFilePath)) {
//						if (!isEmpty(readmePath)) {
//							break;
//						}
//						
//						lastReadmeFilePath = _currentReadmeFilePath;
//					}
					
					if (_upperPath.indexOf("/") > -1) {
						_upperPath = _upperPath.substring(_upperPath.lastIndexOf("/"), _upperPath.length());
					}
					
					if (_upperPath.indexOf("README") > -1){
						String _readmePath = r.replaceAll("\\n", "");
						
						int afterDepthCnt = StringUtils.countMatches(_readmePath, "/");
						int beforeDepthCnt = StringUtils.countMatches(readmePath, "/");
						if (isEmpty(readmePath) || beforeDepthCnt > afterDepthCnt) {
							readmePath = _readmePath;
						}
					}
				}
			}

			
			String readmeFileName = "";
			//STEP 6 : README 파일 내용 출력
			if (!StringUtil.isEmpty(readmePath)){
				if (readmePath.indexOf("*") > -1){
					readmePath = readmePath.substring(0, readmePath.length()-1);
				}
				
				readmeFileName = readmePath;
				
				if (readmeFileName.indexOf("/") > -1) {
					readmeFileName = readmeFileName.substring(readmeFileName.lastIndexOf("/") + 1);
				}
				
				if (readmePath.indexOf(" ") > -1) {
					log.info("do space replase ok");
					
					readmePath = readmePath.replaceAll(" ", "*");
				}
				
				log.info("[API] readmePath : " + readmePath);
				log.info("[API] readmeFileName : " + readmeFileName);
				log.info("[API] VERIFY Copy Readme file START -----------------");
				log.info("[API] VERIFY README MV PATH : " + VERIFY_PATH_DECOMP +"/" + prjId +"/" + readmePath);
				
				if (isChangedPackageFile){
					ShellCommander.shellCommandWaitFor(new String[]{"/bin/bash", "-c", "cp "+VERIFY_PATH_DECOMP +"/" + prjId +"/" + readmePath+ " " + VERIFY_PATH_OUTPUT +"/" + prjId +"/"});
				}
				
				log.info("[API] VERIFY Copy Readme file END -----------------");
			}
			
			//STEP 7 : README 파일 내용 DB 에 저장
			if (doUpdate && packagingFileIdx == 1) {
				log.debug("[API] VERIFY readme 등록");
				
				project.put("prjId", prjId);
				project.put("readmeFileName", readmeFileName);
				project.put("readmeYn", StringUtil.isEmpty(readmeFileName) ? CoConstDef.FLAG_NO : CoConstDef.FLAG_YES);
			
				registReadmeContent(project);
				
				log.debug("[API] VERIFY readme 등록 완료");
			}
			
			//STEP 8 : Verify 동작 후 Except File Result DB 저장
			log.info("[API] VERIFY Read exceptFileContent file START -----------------");
			
			exceptFileContent = CommonFunction.getStringFromFile(VERIFY_PATH_OUTPUT +"/"+prjId+"/except_file_result", VERIFY_PATH_DECOMP +"/" + prjId +"/", checkExceptionWordsList, checkExceptionIgnoreWorksList);
			
			log.info("[API] VERIFY Read exceptFileContent file END -----------------");
			
			// 2017.03.23 yuns contents 용량이 너무 커서 DB로 관리하지 않음 (flag만 처리, empty여부로 체크하기 때문에 내용이 있을 경우 "Y" 만 등록
			project.put("exceptFileContent", !isEmpty(exceptFileContent) ? CoConstDef.FLAG_YES : "");
			project.put("verifyFileContent", !isEmpty(verify_chk_list) ? CoConstDef.FLAG_YES : "");
			
			if (doUpdate) {
				registVerifyContents(project);
			}
			
			log.debug("[API] VERIFY 파일내용 등록 완료");
			
			// 서버 디렉토리를 replace한 내용으로 새로운 파일로 다시 쓴다.
			if (!isEmpty(exceptFileContent)) {
				log.info("[API] VERIFY writhFile exceptFileContent file START -----------------");
				
				FileUtil.writeFile(VERIFY_PATH_OUTPUT +"/" + prjId, CoConstDef.PACKAGING_VERIFY_FILENAME_PROPRIETARY, exceptFileContent.replaceAll(VERIFY_PATH_DECOMP +"/" + prjId +"/", ""));
				
				log.info("[API] VERIFY writhFile exceptFileContent file END -----------------");
			}
			
			if (!isEmpty(verify_chk_list)) {
				log.info("[API] VERIFY writhFile verify_chk_list file START -----------------");
				
				FileUtil.writeFile(VERIFY_PATH_OUTPUT +"/" + prjId, CoConstDef.PACKAGING_VERIFY_FILENAME_FILE_LIST, verify_chk_list.replaceAll(VERIFY_PATH_DECOMP +"/" + prjId +"/", ""));
				
				log.info("[API] VERIFY writhFile verify_chk_list file END -----------------");
			}
			
			resCd="10";
			if (separatorErrFlag) {
				resMsg = getMessage("verify.path.error");
			} else {
				resMsg= getMessage(gValidIdxlist.isEmpty() ? "msg.common.success" : "msg.common.valid");
			}
			
			resMap.put("verifyValid", gValidIdxlist);
			resMap.put("verifyValidMsg", "path not found.");
			resMap.put("fileCounts", gFileCountMap);
			resMap.put("verifyReadme", readmeFileName);
			resMap.put("verifyCheckList", !isEmpty(verify_chk_list) ? CoConstDef.FLAG_YES : "");
			resMap.put("verifyProprietary", !isEmpty(exceptFileContent) ? CoConstDef.FLAG_YES : "");
			
			//path not found.가 1건이라도 있으면 status_verify_yn의 flag는 N으로 저장함.
			// packagingFileId, filePath는 1번만 저장하며, gValidIdxlist의 값때문에 마지막 fileSeq일때 저장함.
			if (doUpdate && packagingFileIdx == fileSeqs.size()) {
				// verify 버튼 클릭시 file path를 저장한다.
				if (gridComponentIds != null && !gridComponentIds.isEmpty()) {
					int seq = 0;
					
					for (String s : gridComponentIds){
						Map<String, Object> param = new HashMap<>();
						param.put("componentId", s);
						param.put("filePath", gridFilePaths.get(seq++));
						
						apiProjectMapper.updateVerifyFilePath(param);
					}
				}
				
				{						
					Map<String, Object> prjParam = new HashMap<>();
					prjParam.put("prjId", prjId);
					prjParam.put("packageFileId", fileSeqs.get(0));
					
					if (!isEmpty(prjInfo.getDistributionStatus())) {
						prjParam.put("statusVerifyYn", "C");
					} else {
						prjParam.put("statusVerifyYn", CoConstDef.FLAG_YES);
					}
					
					apiProjectMapper.updatePackageFile2(prjParam);
				}
				
				
				CommentsHistory commHisBean = new CommentsHistory();
				commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS);
				commHisBean.setReferenceId(prjId); commHisBean.setContents(packagingComment);
				  
				commentService.registComment(commHisBean);
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			
			resCd="20";
			resMsg="process failed. (server error)";
		} finally {
			try {
				if (isChangedPackageFile){
					ShellCommander.shellCommandWaitFor(new String[]{"/bin/bash", "-c", "find " + VERIFY_PATH_DECOMP + " -maxdepth 1 -name "+prjId+" -type d -exec rm -rf {} \\;"});
				}
				
				log.info("[API] VERIFY delete decomp file END -----------------");
			} catch (Exception e2) {
				log.error(e2.getMessage(), e2);
			}
		}
		
		resMap.put("resCd", resCd);
		resMap.put("resMsg", resMsg);
		
		log.debug("[API] verify 처리 완료 resCd : " + resCd);
		log.debug("[API] verify 처리 완료 resMsg : " + resMsg);
		
		return resMap;
	}

	private void registVerifyContents(Map<String, Object> project) {
		apiProjectMapper.updateVerifyContents(project);
	}

	private void registReadmeContent(Map<String, Object> project) {
		apiProjectMapper.updateReadmeContent(project);
	}

	@Override
	public Project getProjectBasicInfo(String prjId) {
		return projectMapper.selectProjectMaster2(prjId);
	}

	@Override
	public void updateVerifyFileCount(ArrayList<String> fileCounts) {
		for (String componentId : fileCounts){
			Map<String, Object> param = new HashMap<>();
			param.put("componentId", componentId);
			param.put("verifyFileCount", " ");
			
			apiProjectMapper.updateVerifyFileCount(param);
		}
	}

	@Override
	public void updateVerifyFileCount(HashMap<String, Object> fileCounts) {
		for (String componentId : fileCounts.keySet()){
			Map<String, Object> param = new HashMap<>();
			param.put("componentId", componentId);
			param.put("verifyFileCount", (String) fileCounts.get(componentId));
			
			apiProjectMapper.updateVerifyFileCount(param);
		}
	}
	
	private String addDecompressionRootPath(String path, boolean flag, String val) {
		return flag ? val : path + "/" + val;
	}

	private Map<String, Integer> setAddFileCount(Map<String, Integer> deCompResultMap, String url, int fileCnt) {
		try {
			url = url.substring(0, url.lastIndexOf("/"));
			
			int pFileCnt = deCompResultMap.get(url);
			deCompResultMap.put(url, fileCnt + pFileCnt);
			
			if (deCompResultMap.get(url.substring(0, url.lastIndexOf("/"))) != null){
				setAddFileCount(deCompResultMap, url, fileCnt);
			}
			
			return deCompResultMap;
		} catch (Exception e) {
			return deCompResultMap;
		}	
	}

	private List<String> sortByValue(Map<String, Integer> map) throws Exception{
		List<String> list = new ArrayList<String>();
        list.addAll(map.keySet());
         
        Collections.sort(list, new Comparator<Object>(){
            public int compare(Object o1,Object o2){
                int o1_depth = o1.toString().split("/").length;
                int o2_depth = o2.toString().split("/").length;
                
                return o1_depth-o2_depth;
            }
        });
        
        return list;
	}

	@Override
	public List<String> getPackageFileList(String prjId) {
		Map<String, Object> packageFile = apiProjectMapper.selectPackageFileList(prjId);
		List<String> packageFileList = new ArrayList<>();
		
		if (packageFile.containsKey("packageFileId")) {
			if (packageFile.get("packageFileId") != null && !("").equals(Integer.toString((int) packageFile.get("packageFileId")))) {
				packageFileList.add(Integer.toString((int) packageFile.get("packageFileId")));
			}
		}
		
		if (packageFile.containsKey("packageFileId2")) {
			if (packageFile.get("packageFileId2") != null && !("").equals(Integer.toString((int) packageFile.get("packageFileId2")))) {
				packageFileList.add(Integer.toString((int) packageFile.get("packageFileId2")));
			}
		}
		
		if (packageFile.containsKey("packageFileId3")) {
			if (packageFile.get("packageFileId3") != null && !("").equals(Integer.toString((int) packageFile.get("packageFileId3")))) {
				packageFileList.add(Integer.toString((int) packageFile.get("packageFileId3")));
			}
		}
		
		return packageFileList;
	}

	@SuppressWarnings("unchecked")
	@Override
	public void registBom(String prjId, String merge, String userId) {
		boolean isAndroidBom = false;
		Map<String, Object> paramMap = new HashMap<String, Object>();
		paramMap.put("prjIdList", new String[] {prjId});
		List<Map<String, Object>> list = apiProjectMapper.selectProject(paramMap);
		if (CollectionUtils.isNotEmpty(list)) {
			if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(String.valueOf(list.get(0).getOrDefault("notice", "")))) {
				isAndroidBom = true;
			}
		}
		
		String standardCvssScore = String.valueOf(CoCodeManager.getCodeExpString(CoConstDef.CD_VULNERABILITY_MAILING_SCORE, CoConstDef.CD_VULNERABILITY_MAILING_SCORE_STANDARD));
        
        ProjectIdentification identification = new ProjectIdentification();
        ProjectIdentification paramBean = new ProjectIdentification();
        
        paramBean.setReferenceId(prjId);
        identification.setReferenceId(prjId);
        if (!isAndroidBom) {
            identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
        } else {
            identification.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_ANDROID_BOM);
        }
        identification.setMerge(CoConstDef.FLAG_NO);
        paramBean.setReferenceDiv(identification.getReferenceDiv());
        
        List<OssComponents> componentId = projectMapper.selectComponentId(identification);
        List<ProjectIdentification> bomComponentsList = new ArrayList<>();
        
        List<ProjectIdentification> bomList = !isAndroidBom ? projectMapper.selectBomList(identification) : projectMapper.selectOtherBomList(identification);
        List<String> adminCheckComponentIds = new ArrayList<>();
        Map<String, Vulnerability> securityDataMap = new HashMap<>();
        
        if (CollectionUtils.isNotEmpty(bomList)) {
            for (ProjectIdentification pi : bomList) {
                if (CoConstDef.FLAG_YES.equals(pi.getAdminCheckYn())) {
                    adminCheckComponentIds.add(pi.getRefComponentId());
                }
            }
            
            paramBean.setStandardScore(Float.valueOf(standardCvssScore));
            List<Vulnerability> securityDataList = projectMapper.selectSecurityListForProject(paramBean);
    		if (CollectionUtils.isNotEmpty(securityDataList)) {
				securityDataMap = securityDataList.stream()
								        .filter(v -> !"Fixed".equalsIgnoreCase(v.getVulnerabilityResolution()))
								        .collect(Collectors.toMap(
    							            v -> (v.getOssName() + "_" + avoidNull(v.getOssVersion())).toUpperCase(),
    							            v -> v,
    							            (existing, replacement) -> {
    							            	double score1 = !isEmpty(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
    							                double score2 = (replacement.getCvssScore() != null) ? Double.parseDouble(String.valueOf(replacement.getCvssScore())) : 0.0;
    							                return score1 >= score2 ? existing : replacement;
    							            }
    							        ));
    		}
        }
        
        paramBean.setMerge(merge);
        paramBean.setRoleOutLicense(CoCodeManager.CD_ROLE_OUT_LICENSE);
        paramBean.setSaveBomFlag(CoConstDef.FLAG_YES);
        Map<String, Object> mergeListMap = projectService.getIdentificationGridList(paramBean);
        
        if (mergeListMap != null && mergeListMap.get("rows") != null) {
            List<ProjectIdentification> registBomList = (mergeListMap != null) ? (List<ProjectIdentification>) mergeListMap.get("rows") : null;
            if (CollectionUtils.isNotEmpty(registBomList)) {
            	for (ProjectIdentification bean : registBomList) {
                    bean.setRefDiv(bean.getReferenceDiv());
                    if (!isAndroidBom) {
                    	bean.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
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
                    
                    bean = CommonFunction.findOssIdAndName(bean);
                    
                    if (!isEmpty(bean.getCopyrightText())) {
                        String[] copyrights = bean.getCopyrightText().split("\\|");
                        String copyrightText  = Arrays.stream(copyrights).distinct().collect(Collectors.joining("\n"));
                        bean.setCopyrightText(copyrightText);
                    }
                    
                    List<OssComponentsLicense> licenseList = CommonFunction.findOssLicenseIdAndName(bean.getOssId(), bean.getOssComponentsLicenseList());
                    bean.setOssComponentsLicenseList(licenseList);
                    bomComponentsList.add(bean);
                }
            }
        }
        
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
        
        {
        	final Project _tempPrjInfo = projectMapper.selectProjectMaster2(prjId);
            if (isEmpty(_tempPrjInfo.getIdentificationStatus())) {
                _tempPrjInfo.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_PROGRESS);
                projectMapper.updateIdentifcationProgress(_tempPrjInfo);
            }
        }
        
        Map<String, Vulnerability> targetSecurityDataMap = new HashMap<>();
        if (hasNewBomData) {
        	paramBean.setStandardScore(Float.valueOf(standardCvssScore));
            List<Vulnerability> securityDataList = projectMapper.selectSecurityListForProject(paramBean);
    		if (CollectionUtils.isNotEmpty(securityDataList)) {
				targetSecurityDataMap = securityDataList.stream()
								        .filter(v -> !"Fixed".equalsIgnoreCase(v.getVulnerabilityResolution()))
								        .collect(Collectors.toMap(
    							            v -> (v.getOssName() + "_" + avoidNull(v.getOssVersion())).toUpperCase(),
    							            v -> v,
    							            (existing, replacement) -> {
    							            	double score1 = !isEmpty(existing.getCvssScore()) ? Double.parseDouble(String.valueOf(existing.getCvssScore())) : 0.0;
    							                double score2 = (replacement.getCvssScore() != null) ? Double.parseDouble(String.valueOf(replacement.getCvssScore())) : 0.0;
    							                return score1 >= score2 ? existing : replacement;
    							            }
    							        ));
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
            commHisBean.setLoginUserName(userId);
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
	
	private Collection<? extends OssComponentsLicense> getInsertOssComponentLicenseList(List<ProjectIdentification> ossComponentList) {
		final List<OssComponentsLicense> insertOssComponentLicenseList = new ArrayList<>();
		ossComponentList.stream()
		.filter(regComponet -> !CollectionUtils.isEmpty(regComponet.getOssComponentsLicenseList()))
		.forEach(regComponet -> regComponet.getOssComponentsLicenseList().forEach(_license -> {
			_license.setComponentId(regComponet.getComponentId());
			insertOssComponentLicenseList.add(_license);
		}));
		return insertOssComponentLicenseList;
	}

	@Override
	public int existProjectCntBomCompare(Map<String, Object> paramMap) {
		String ossReportFlag = (String) paramMap.get("ossReportFlag");
		@SuppressWarnings("unchecked")
		List<String> prjIdList = (List<String>) paramMap.get("prjId");
		
		if (prjIdList != null) {
			if (isEmpty(ossReportFlag)) {
				ossReportFlag = CoConstDef.FLAG_NO;
				
				paramMap.put("ossReportFlag", ossReportFlag);
			}
			
			return apiProjectMapper.selectProjectCount(paramMap);
		}
		
		return 0;
	}

	@Override
	public boolean existLdapUserToEmail(String email) {
		boolean ldapCheckFlag = false;
		try {
			LdapTemplate ldapTemplate = new LdapTemplate(makeLdapContextSource());
			ldapTemplate.afterPropertiesSet();
		
			@SuppressWarnings({ "unchecked", "rawtypes" })
			List<String[]> result = ldapTemplate.search(query().where("mail").is(email), new AttributesMapper() {
				public Object mapFromAttributes(Attributes attrs) throws NamingException {
					String mail = (String) attrs.get("mail").get();
					String displayName = (String) attrs.get("displayname").get();
					
					mail = mail.replace("mail:", "").trim();
					displayName = displayName.replace("displayName:", "").trim();
					
					return new String[] {mail, displayName};
				}
			});
			
			if (CollectionUtils.isNotEmpty(result)) {
				ldapCheckFlag = true;
			}
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
		
		return ldapCheckFlag;
	}
	
	private LdapContextSource makeLdapContextSource() {
		String LDAP_SEARCH_DOMAIN = CoCodeManager.getCodeExpString(CoConstDef.CD_LOGIN_SETTING, CoConstDef.CD_LDAP_DOMAIN);
		String LDAP_SEARCH_ID = CoCodeManager.getCodeExpString(CoConstDef.CD_LDAP_SEARCH_INFO, CoConstDef.CD_DTL_LDAP_SEARCH_ID);
		String LDAP_SEARCH_PW = CoCodeManager.getCodeExpString(CoConstDef.CD_LDAP_SEARCH_INFO, CoConstDef.CD_DTL_LDAP_SEARCH_PW);
		
		LdapContextSource contextSource = new LdapContextSource();
		try {
			contextSource.setUrl(CoConstDef.AD_LDAP_LOGIN.LDAP_SERVER_URL.getValue());
			contextSource.setBase("OU=LGE Users,DC=LGE,DC=NET");
			contextSource.setUserDn(LDAP_SEARCH_ID+LDAP_SEARCH_DOMAIN);
			contextSource.setPassword(LDAP_SEARCH_PW);
			CommonFunction.setSslWithCert();
			contextSource.afterPropertiesSet();
		} catch (Exception e) {
			log.error(e.getMessage(), e);
		}
		
		return contextSource;
	}

	@Override
	public boolean existsWatcherByEmail(String prjId, String email) {
		return apiProjectMapper.existsWatcherByEmail(prjId, email) > 0 ? false : true;
	}

	@Override
	public void insertWatcher(Map<String, Object> paramMap) {
		apiProjectMapper.insertWatcher(paramMap);
	}

	@Override
	public Project selectProjectMaster(String prjId) {
		return projectMapper.selectProjectMaster(prjId);
	}

	@SuppressWarnings("unchecked")
	@Override
	public void getIdentificationGridList(String prjId, String code, List<ProjectIdentification> ossComponentList, List<List<ProjectIdentification>> ossComponentsLicenseList, List<Map<String, Object>> gridDataList) {
		ProjectIdentification identification = new ProjectIdentification();
		identification.setReferenceId(prjId);
		identification.setReferenceDiv(code);
		Map<String, Object> map = projectService.getIdentificationGridList(identification, true);
		
		if (gridDataList != null) {
			T2CoProjectValidator pv = new T2CoProjectValidator();
			pv.setProcType(pv.PROC_TYPE_IDENTIFICATION_ANDROID);
			pv.setAppendix("projectId", avoidNull(identification.getReferenceId()));
			pv.setAppendix("mainList", (List<ProjectIdentification>) map.get("mainData"));
			pv.setAppendix("subListMap", (Map<String, List<ProjectIdentification>>) map.get("subData"));
			T2CoValidationResult vr = pv.validate(new HashMap<>());
			map.replace("mainData", CommonFunction.identificationSortByValidInfo((List<ProjectIdentification>) map.get("mainData"), vr.getValidMessageMap(), vr.getDiffMessageMap(), vr.getInfoMessageMap(), false, true));
		}
		
		if (map.containsKey("mainData")) {
			List<ProjectIdentification> gridDatas = (List<ProjectIdentification>) map.get("mainData");
			if (gridDatas != null && !gridDatas.isEmpty()) {
				if (gridDataList == null) {
					List<List<ProjectIdentification>> gridDataLicenses = CommonFunction.setOssComponentLicense(gridDatas);
					Map<String, Object> remakeComponentsMap = CommonFunction.remakeMutiLicenseComponents(gridDatas, gridDataLicenses);
					ossComponentList.addAll((List<ProjectIdentification>) remakeComponentsMap.get("mainList"));
					ossComponentsLicenseList.addAll((List<List<ProjectIdentification>>) remakeComponentsMap.get("subList"));
				} else {
					for (ProjectIdentification gridData : gridDatas) {
						Map<String, Object> gridMap = new HashMap<>();
						gridMap.put("ossName", avoidNull(gridData.getOssName()));
						gridMap.put("ossVersion", avoidNull(gridData.getOssVersion()));
						gridMap.put("licenseType", avoidNull(gridData.getLicenseType()));
						gridMap.put("licenseName", avoidNull(gridData.getLicenseName()));
						gridDataList.add(gridMap);
					}
				}
			}
		}
	}

	@Override
	public void updateSubStatus(Map<String, Object> param) {
		apiProjectMapper.updateProjectSubStatus(param);

		apiProjectMapper.resetOssComponentsAndLicense((String)param.get("referenceId"), (String)param.get("referenceDiv"));
		
//		List<String> componentIds = apiProjectMapper.selectComponentId(param);
//		
//		for (String componentId : componentIds) {
//			apiProjectMapper.deleteOssComponentsLicense(componentId);
//		}
//		
//		apiProjectMapper.deleteOssComponents(param);
	}

	@Override
	@Transactional
	public Map<String, Object> registProjectOssComponent(Map<String, Object> param, String referenceDiv) {
		Map<String, Object> responseMap = new HashMap<String, Object>();
		
		String targetPrjId = (String) param.getOrDefault("targetPrjId", null);
		String prjIdToLoad = (String) param.getOrDefault("prjIdToLoad", null);
		String prjNameToLoad = (String) param.getOrDefault("prjNameToLoad", null);
		String prjVersionToLoad = (String) param.getOrDefault("prjVersionToLoad", null);
		boolean resetFlag = Boolean.TRUE.equals(param.get("resetFlag"));

		// check the existence of target Project by targetId
		Project targetProjectParam = new Project();
		targetProjectParam.setPrjId(targetPrjId);
		targetProjectParam.setReferenceDiv(referenceDiv);
		
		List<Project> targetProjectInfo = apiProjectMapper.getProjectInfo(targetProjectParam);
		
		if (targetProjectInfo == null || targetProjectInfo.isEmpty()) {
			responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
			responseMap.put("msg", "Target project does not exist");
			return responseMap;
		} else {
			if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(avoidNull(targetProjectInfo.get(0).getNoticeType()))) {
				responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
			    responseMap.put("msg", "Fail to load (Target Project to load is Android/Yocto).");
			    return responseMap;
			}
		}

		// Check the existence of the project to load
		Project registProjectParam = new Project();
		registProjectParam.setPrjId(prjIdToLoad);
		registProjectParam.setPrjName(prjNameToLoad);
		registProjectParam.setPrjVersion(prjVersionToLoad);
		registProjectParam.setReferenceDiv(referenceDiv);
		registProjectParam.setIdentificationStatus(CoConstDef.CD_DTL_IDENTIFICATION_STATUS_CONFIRM);

		List<Project> projectToLoadInfo = apiProjectMapper.getProjectInfo(registProjectParam);

		if (projectToLoadInfo == null || projectToLoadInfo.isEmpty()) {
			responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
			if (isEmpty(prjIdToLoad)) {
				responseMap.put("msg", "prjNameToLoad does not exist.");
			} else {
				responseMap.put("msg", "prjIdToLoad does not exist.");
			}
		    
		    return responseMap;
		} else {
			if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(avoidNull(projectToLoadInfo.get(0).getNoticeType()))) {
				responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
			    responseMap.put("msg", "Fail to load (Project to load is Android/Yocto).");
			    return responseMap;
			}
		}

		if (projectToLoadInfo.size() > 1) {
			responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
		    responseMap.put("msg", "Fail to load (more than 2 search results)");
		    return responseMap;
		}

		// If prjIdToLoad is empty, set it to the first found project ID
		if (StringUtils.isEmpty(prjIdToLoad)) {
		    prjIdToLoad = projectToLoadInfo.get(0).getPrjId();
		    registProjectParam.setPrjId(prjIdToLoad);
		}
		
		// Check for duplication in the loaded list and load to project
		if (!resetFlag) {
		    List<Project> loadedList = projectMapper.selectAddList(targetProjectParam);
		    
		    for (Project project : loadedList) {
		        if (project.getReferenceId().equals(prjIdToLoad)) {
		        	responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
		        	responseMap.put("msg", "Project to load is already loaded");
		            return responseMap;
		        }
		    }
		}

		Project registOssComponentParam = new Project();
		registOssComponentParam.setReferenceId(prjIdToLoad);
		registOssComponentParam.setReferenceDiv(referenceDiv);
		
		List<ProjectIdentification> components = apiProjectMapper.selectOssComponentsList(registOssComponentParam);
		List<OssComponentsLicense> licenses;

		if (components == null || components.isEmpty()) {
			responseMap.put("code", CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE);
        	responseMap.put("msg", "There is no data in the retrieved project");
            return responseMap;
		}
		
		targetProjectParam.setReferenceId(targetPrjId);
		int ossComponentIdx = 1;

		if (resetFlag) {
		    // Set parameters to delete OSS components of the target project
		    ProjectIdentification projectIdParam = new ProjectIdentification();
		    projectIdParam.setReferenceId(targetPrjId);
		    projectIdParam.setReferenceDiv(referenceDiv);

		    List<OssComponents> componentList = projectMapper.selectComponentId(projectIdParam);
		    List<String> deleteComponentIds = new ArrayList<>();

		    // Delete licenses of OSS components and collect component IDs
		    for (OssComponents component : componentList) {
		        projectMapper.deleteOssComponentsLicense(component);
		        deleteComponentIds.add(component.getComponentId());
		    }

		    // Use the collected component IDs to delete the OSS components of the target project
		    if (!deleteComponentIds.isEmpty()) {
		        OssComponents deleteParam = new OssComponents();
		        deleteParam.setReferenceDiv(referenceDiv);
		        deleteParam.setReferenceId(targetPrjId);
		        deleteParam.setOssComponentsIdList(deleteComponentIds);

		        projectMapper.deleteOssComponentsWithIds2(deleteParam);
		    }
		} else {
			ossComponentIdx = projectMapper.selectOssComponentMaxIdx(targetProjectParam);
		}

		int count = 0;
		for (ProjectIdentification bean : components) {
			bean.setReferenceId(targetPrjId);
			bean.setReportFileId(null);
			licenses = projectMapper.selectOssComponentsLicenseList(bean);
			bean.setComponentIdx(String.valueOf(ossComponentIdx++));
			String loadToListComment = "(From Prj " + prjIdToLoad + ")";
			bean.setComments(loadToListComment);
			bean.setRefLoadedVal(prjIdToLoad);
			projectMapper.insertSrcOssList(bean);

			for (OssComponentsLicense licenseBean : licenses) {
				licenseBean.setComponentId(bean.getComponentId());
				projectMapper.registComponentLicense(licenseBean);
			}
			count++;
		}
		
		// Insert the project information list to load
		Project addProjectParam = new Project();
		addProjectParam.setPrjId(targetPrjId);
		addProjectParam.setReferenceId(prjIdToLoad);
		addProjectParam.setReferenceDiv(referenceDiv);
		addProjectParam.setComponentCount(Integer.toString(count));

		if (resetFlag) {
		    projectService.existsAddList(targetProjectParam);
		}

		projectService.insertAddList(Collections.singletonList(addProjectParam));

	    return responseMap;
	}

	public void processResetTab(String tabName, Project projectMaster, List<ProjectIdentification> ossComponents, List<List<ProjectIdentification>> ossComponentsLicense) {
		Project project = new Project();
		project.setPrjId(projectMaster.getPrjId());
		switch(tabName) {
			case "DEP":
				project.setIdentificationSubStatusDep("Y");
				project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_DEP);
				project.setCsvFile(projectMaster.getDepCsvFile());
				project.setDepCsvFileId("");
				projectService.registDepOss(ossComponents, ossComponentsLicense, project);

				break;
			case "SRC":
				project.setIdentificationSubStatusSrc("Y");
				project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_SRC);
				project.setCsvFile(projectMaster.getCsvFile());
				project.setSrcCsvFileId("");
				projectService.registSrcOss(ossComponents, ossComponentsLicense, project);
				break;
			case "BIN":
				project.setIdentificationSubStatusBin("Y");
				project.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BIN);
				project.setCsvFile(projectMaster.getBinCsvFile());
				project.setBinCsvFileId("");
				projectService.registBinOss(ossComponents, ossComponentsLicense, project);
				break;
		}
		projectService.existsAddList(project);
		projectService.insertAddList(new ArrayList<Project>());
	}
}
