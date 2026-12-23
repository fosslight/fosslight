/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package oss.fosslight.api.controller.v2;

import com.google.gson.reflect.TypeToken;
import io.swagger.annotations.*;
import lombok.RequiredArgsConstructor;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.core.env.Environment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.HtmlUtils;
import oss.fosslight.CoTopComponent;
import oss.fosslight.api.advice.CProjectNotAvailableException;
import oss.fosslight.api.advice.CProjectNotFoundException;
import oss.fosslight.api.annotation.ApiCommonResponses;
import oss.fosslight.api.doc.example.ProjectApiExampleConstants;
import oss.fosslight.api.service.RestResponseService;
import oss.fosslight.common.CoCodeManager;
import oss.fosslight.common.CoConstDef;
import oss.fosslight.common.CommonFunction;
import oss.fosslight.common.Url;
import oss.fosslight.common.Url.APIV2;
import oss.fosslight.domain.*;
import oss.fosslight.repository.CodeMapper;
import oss.fosslight.repository.NoticeMapper;
import oss.fosslight.service.*;
import oss.fosslight.util.ExcelDownLoadUtil;
import oss.fosslight.util.ExcelUtil;
import oss.fosslight.api.validator.ValuesAllowed;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import javax.validation.constraints.Min;
import java.lang.reflect.Type;
import java.util.*;

@Api(tags = {"03. Project"}, description = " ")
@RequiredArgsConstructor
@ApiCommonResponses
@RestController
@RequestMapping(value = "/api/v2")
@Validated
public class ApiProjectV2Controller extends CoTopComponent {
    private static final String KEY_ERROR_MESSAGE = "errorMessage";
    private static final String KEY_VALID_ERROR = "validError";
    private static final String FILE_INFORMATION_NOT_FOUND_MESSAGE = "File information not found.";


    @Resource
    private Environment env;
    private String RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX;

    @PostConstruct
    public void setResourcePathPrefix() {
        RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX = CommonFunction.emptyCheckProperty("export.template.path", "/template");
    }

    private boolean ldapCheckFlag = CoConstDef.FLAG_YES.equals(avoidNull(CommonFunction.getProperty("ldap.check.flag"))) ? true : false;

    private final RestResponseService responseService;

    private final T2UserService userService;

    private final ApiProjectService apiProjectService;

    private final FileService fileService;

    private final ApiFileService apiFileService;

    private final CommentService commentService;

    private final ProjectService projectService;

    private final HistoryService historyService;

    private final VerificationService verificationService;

    private final CodeMapper codeMapper;

    private final NoticeMapper noticeMapper;

    protected static final Logger log = LoggerFactory.getLogger("DEFAULT_LOG");
    protected static final Logger auditLog = LoggerFactory.getLogger("apiaudit");


    @ApiOperation(value = "프로젝트 목록 조회", notes = "조회 권한이 있는 프로젝트를 조건과 페이지 정보로 검색합니다. 조회 결과가 없으면 빈 list와 totalCount 0을 반환합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "조회 성공", response = Map.class,
                    examples = @Example(@ExampleProperty(mediaType = "application/json", value = ProjectApiExampleConstants.PROJECT_LIST_SEARCH_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 400, message = "잘못된 요청 - page 또는 countPerPage가 1 미만", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Input value=0. page must be larger than 1\"}")))
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_SEARCH})
    public ResponseEntity<Map<String, Object>> selectProjectList(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project Name", required = false) @RequestParam(required = false) String prjName,
            @ApiParam(value = "Project Name exact match (Y: true, N: false)", allowableValues = "Y,N", required = false) @RequestParam(required = false, defaultValue = "N") String prjNameExactYn,
            @ApiParam(value = "project ID List", required = false) @RequestParam(required = false) String[] prjIdList,
            @ApiParam(value = "Division (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String division,
            @ApiParam(value = "Model Name", required = false) @RequestParam(required = false) String modelName,
            @ApiParam(value = "Model Name exact match (Y: true, N: false)", allowableValues = "Y,N", required = false) @RequestParam(required = false, defaultValue = "N") String modelNameExactYn,
            @ApiParam(value = "Create Date (Format: fromDate-toDate > yyyymmdd-yyyymmdd)", required = false) @RequestParam(required = false) String createDate,
            @ApiParam(value = "Status (PROG:progress, REQ:Request, REV:Review, COMP:Complete, DROP:Drop)", required = false, allowableValues = "PROG,REQ,REV,COMP,DROP") @RequestParam(required = false) String status,
            @ApiParam(value = "Update Date (Format: fromDate-toDate > yyyymmdd-yyyymmdd)", required = false) @RequestParam(required = false) String updateDate,
            @ApiParam(value = "Creator", required = false) @RequestParam(required = false) String creator,
            @ApiParam(value = "OSS Name", required = false) @RequestParam(required = false) String ossName,
            @ApiParam(value = "OSS Version", required = false) @RequestParam(required = false) String ossVersion,
            @ApiParam(value = "Count Per Page (max: 1000)", required = false)
            @Min(value = 1, message = "Input value=${validatedValue}. countPerPage must be larger than {value}") @RequestParam(required = false, defaultValue = "1000") int countPerPage,
            @ApiParam(value = "Page", required = false)
            @Min(value = 1, message = "Input value=${validatedValue}. page must be larger than {value}") @RequestParam(required = false, defaultValue = "1") int page) {

        // 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceIds={}",
                APIV2.FOSSLIGHT_API_PROJECT_SEARCH, userInfo.getUserId(),
                prjIdList == null ? null : String.join(",", prjIdList));
        Map<String, Object> resultMap = new HashMap<String, Object>();
        Map<String, Object> paramMap = new HashMap<String, Object>();

        CommonFunction.splitDate(createDate, paramMap, "-", "createDate");
        CommonFunction.splitDate(updateDate, paramMap, "-", "updateDate");

//			paramMap.put("userRole", userInfo.getAuthority());
        paramMap.put("creator", creator);
        paramMap.put("userId", userInfo.getUserId());
        paramMap.put("userRole", userRole(userInfo));
        paramMap.put("division", division);
        paramMap.put("modelName", modelName);
        paramMap.put("modelNameExactYn", modelNameExactYn);
        paramMap.put("status", status);
        paramMap.put("prjIdList", prjIdList);
        paramMap.put("prjName", prjName);
        paramMap.put("prjNameExactYn", prjNameExactYn);
        paramMap.put("countPerPage", countPerPage);
        paramMap.put("offset", (page - 1) * countPerPage);
        if (!isEmpty(ossName)) {
            paramMap.put("ossName", ossName);
        }
        if (!isEmpty(ossVersion)) {
            paramMap.put("ossVersion", ossVersion);
        }

        resultMap = apiProjectService.selectProjectList(paramMap);

        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @ApiOperation(value = "프로젝트 모델 목록 조회", notes = "prjIdList에 지정한 프로젝트별 모델 목록과 배포명을 조회합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "조회 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = ProjectApiExampleConstants.PROJECT_MODEL_LIST_SEARCH_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 400, message = "잘못된 요청 - prjIdList 누락", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"error\":\"Bad Request\",\"message\":\"'prjIdList' parameter is missing or misspelled\"}")))
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_MODEL_SEARCH})
    public ResponseEntity<Map<String, Object>> selectModelList(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "project ID List", required = true) @RequestParam(required = true) String[] prjIdList) {

        // 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceIds={}",
                APIV2.FOSSLIGHT_API_MODEL_SEARCH, userInfo.getUserId(), String.join(",", prjIdList));
        Map<String, Object> resultMap = new HashMap<String, Object>();

        Map<String, Object> paramMap = new HashMap<String, Object>();
        paramMap.put("prjIdList", prjIdList);
        resultMap = apiProjectService.selectModelList(paramMap);

        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @ApiOperation(value = "프로젝트 모델 목록 수정", notes = "모델명|카테고리|출시일(yyyyMMdd) 형식의 목록으로 프로젝트 모델을 교체합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "수정 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true}"))),
            @ApiResponse(code = 400, message = "잘못된 요청 - modelListToUpdate 누락", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"error\":\"Bad Request\",\"message\":\"'modelListToUpdate' parameter is missing or misspelled\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}")))
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_MODEL_UPDATE})
    public ResponseEntity<Map<String, Object>> updateModelList(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(required = true, name = "id") String prjId,
            @ApiParam(
                    value = "Model List, in format of: ${MODEL_NAME}|${CATEGORY}|${yyyyMMdd} (ex. MODEL_NAME|ETC > Etc|20220428)",
                    required = true
            )
            @RequestParam(required = true)
            String[] modelListToUpdate
    ) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_MODEL_UPDATE, userInfo.getUserId(), prjId);
        Map<String, Object> resultMap = new HashMap<String, Object>();
        Map<String, List<Project>> modelList = null;

        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(prjId);
        }

        Project project = projectService.getProjectBasicInfo(prjId);
        if (modelListToUpdate != null) {
            List<String[]> models = new ArrayList<>();
            for (String strModel : modelListToUpdate) {
                String[] model = strModel.replaceAll("\"", "").split("\\|");
                if (model.length > 2) {
                    models.add(model);
                }
            }
            if (models.size() > 0) {
                modelList = ExcelUtil.readModelFromList(models, prjId, CoConstDef.FLAG_YES, "0", project.getDistributeTarget());
            }
        }

        if (modelList != null) {
            project.setModelList(modelList.get("currentModelList"));
            projectService.insertProjectModel(project);
            resultMap.put("success", true);
            return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }

        return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ApiOperation(value = "파일로 프로젝트 모델 목록 수정", notes = "스프레드시트의 모델 목록으로 프로젝트 모델을 교체합니다. 파일명에 xls가 포함되어야 하며 최대 크기는 15MB입니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "수정 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true}"))),
            @ApiResponse(code = 400, message = "잘못된 요청 - 파일 누락 또는 파싱 실패\n\n* `The parameter is invalid.`\n* `Error while parsing given file`", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Error while parsing given file\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}"))),
            @ApiResponse(code = 413, message = "파일 형식 오류 또는 50MB 이상", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"File size exceeded. (Max size: 50MB for oss report, 4GB for packaging file)\"}"))),
            
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_MODEL_UPDATE_UPLOAD_FILE})
    public ResponseEntity<Map<String, Object>> updateModelListUploadFile(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Model List (Spread sheet)", required = false) @RequestPart(required = false) MultipartFile modelReport) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_MODEL_UPDATE_UPLOAD_FILE, userInfo.getUserId(), prjId);
        Map<String, Object> resultMap = new HashMap<String, Object>();
        Map<String, List<Project>> modelList = null;

        if (modelReport == null) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        } else {
            if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
                throw new CProjectNotAvailableException(prjId);
            }
            try {
                Project project = projectService.getProjectBasicInfo(prjId);
                if (modelReport != null) {
                    if (modelReport.getOriginalFilename().contains("xls") // Allowed file extension: xls, xlsx, xlsm
                            && CoConstDef.CD_XLSX_UPLOAD_FILE_SIZE_LIMIT > modelReport.getSize()) { // Max file size :15MB
                        modelList = ExcelUtil.getModelList(modelReport, CommonFunction.emptyCheckProperty("upload.path", "/upload"),
                                project.getDistributeTarget(), prjId, CoConstDef.FLAG_YES, "0");
                    } else {
                        return responseService.errorResponse(HttpStatus.PAYLOAD_TOO_LARGE);
                    }
                }

                if (modelList != null) {
                    project.setModelList(modelList.get("currentModelList"));
                    projectService.insertProjectModel(project);
                    resultMap.put("success", true);
                    return ResponseEntity.ok(resultMap);
                }
            } catch (IndexOutOfBoundsException e) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Error while parsing given file");
            }
        }

        return responseService.errorResponse(HttpStatus.BAD_REQUEST);
//		return responseService.getFailResult(errorCode, CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, errorCode));
    }

    @ApiOperation(value = "프로젝트 생성", notes = "프로젝트 기본 정보와 Notice 설정을 등록하고 생성된 프로젝트 ID를 반환합니다. 코드 값은 /api/v2/codes에서 확인할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "생성 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"prjId\":\"123\"}"))),
            @ApiResponse(code = 400, message = "필수값 누락, 코드값 오류 또는 중복 프로젝트\n\n* `Valid OS type code is required.`\n* `Valid distribution type code is invalid.`\n* `Valid distribution site type code is invalid.`\n* `Network server type parameter must be either Y or N.`\n* `Notice type code is invalid.`\n* `Must select 'noticeTypeEtc' code for Platform-generated type`\n* `noticeTypeEtc code is invalid.`\n* `Priority code is invalid`\n* `Project '{name} ({version})' already exists`", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Valid OS type code is required.\"}")))
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_CREATE})
    public ResponseEntity<Map<String, Object>> createProject(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project Name (Duplicate not allowed)", required = true) @RequestParam(required = true) String prjName,
            @ApiParam(value = "Project Version", required = false) @RequestParam(required = false) String prjVersion,
            @ApiParam(value = "OS Type (Check the input value with /api/v2/codes)", required = true) @RequestParam(required = true) String osType,
            @ApiParam(value = "OS Type etc", required = false) @RequestParam(required = false) String osTypeEtc,
            @ApiParam(value = "Distribution Type (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String distributionType,
            @ApiParam(value = "Distribution Site (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String distributionSite,
            @ApiParam(value = "Network Service (YES : Y, NO : N)", required = false, allowableValues = "Y,N") @RequestParam(required = false) String networkServerType,
            @ApiParam(value = "OSS Notice (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String noticeType,
            @ApiParam(value = "Notice Platform (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String noticeTypeEtc,
            @ApiParam(value = "Priority (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String priority,
            @ApiParam(value = "Visible to everyone? (YES : Y, NO : N)", required = false, allowableValues = "Y,N") @RequestParam(required = false, defaultValue = "Y") String publicYn,
            @ApiParam(value = "User Comment", required = false) @RequestParam(required = false) String userComment,
            @ApiParam(value = "Additional Information", required = false) @RequestParam(required = false) String additionalInformation) {

        // 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT",
                APIV2.FOSSLIGHT_API_PROJECT_CREATE, userInfo.getUserId());
        Map<String, Object> result = new HashMap<String, Object>();

        Map<String, Object> paramMap = new HashMap<String, Object>();

            String osTypeStr = CoCodeManager.getCodeString(CoConstDef.CD_OS_TYPE, osType);

            if (isEmpty(osTypeStr)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Valid OS type code is required.");
            }

            if (!isEmpty(distributionType)) {
                String distributionTypeStr = CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTION_TYPE, distributionType);

                if (isEmpty(distributionTypeStr)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Valid distribution type code is invalid.");
                }
            } else {
                distributionType = CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL;
            }

            if (!isEmpty(distributionSite)) {
                String distributionSiteStr = CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTE_CODE, distributionSite);

                if (isEmpty(distributionSiteStr)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Valid distribution site type code is invalid.");
                }
            } else {
                distributionSite = CoConstDef.CD_DTL_DISTRIBUTE_LGE;
            }


            if (!isEmpty(networkServerType)) {
                if (!CoConstDef.FLAG_YES.equals(networkServerType)
                        && !CoConstDef.FLAG_NO.equals(networkServerType)) { // NETWORK Service Only는 Y / N만 선택 가능함.

                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, String.format("Network server type parameter must be either %s or %s.", CoConstDef.FLAG_YES, CoConstDef.FLAG_NO));
                }
            } else {
                networkServerType = CoConstDef.FLAG_NO;
            }

            if (isEmpty(noticeType)) {
                if (!isEmpty(noticeTypeEtc)) {
                    String noticeTypeEtcStr = CoCodeManager.getCodeString(CoConstDef.CD_PLATFORM_GENERATED, noticeTypeEtc);

                    if (!isEmpty(noticeTypeEtcStr)) {
                        noticeType = CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED;
                    } else if (isEmpty(noticeTypeEtcStr)) {
                        return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Notice type etc code is invalid.");
                    }
                } else {
                    noticeType = CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL;
                }
            } else if (!isEmpty(noticeType)) {
                if (!CoCodeManager.checkValidCodeDtl(CoConstDef.CD_NOTICE_TYPE, noticeType)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Notice type code is invalid.");
                }
            }

            if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(noticeType)) {
                if (isEmpty(noticeTypeEtc)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Must select 'noticeTypeEtc' code for Platform-generated type");
                }
                if (!CoCodeManager.checkValidCodeDtl(CoConstDef.CD_PLATFORM_GENERATED, noticeTypeEtc)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "noticeTypeEtc code is invalid.");
                }
            } else {
                noticeTypeEtc = "";
            }

            if (!isEmpty(priority)) {
                String priorityStr = CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_PRIORITY, priority);

                if (isEmpty(priorityStr)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Priority code is invalid");
                }
            } else {
                priority = CoConstDef.CD_PRIORITY_P2;
            }

            paramMap.put("prjName", prjName);
            paramMap.put("prjVersion", avoidNull(prjVersion, ""));
            paramMap.put("osType", osType);
            paramMap.put("osTypeEtc", osTypeEtc);
            paramMap.put("distributionType", distributionType);
            paramMap.put("distributionSite", distributionSite);
            paramMap.put("networkServerType", networkServerType);
            paramMap.put("priority", priority);
            paramMap.put("loginUserName", userInfo.getUserId());
            paramMap.put("publicYn", publicYn);
            paramMap.put("comment", avoidNull(additionalInformation, ""));
            paramMap.put("noticeType", avoidNull(noticeType, CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL));
            paramMap.put("noticeTypeEtc", noticeTypeEtc);


            result = apiProjectService.createProject(paramMap);

            if (result == null || result.isEmpty()) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST,
                        String.format("Project '%s%s' already exists", prjName, avoidNull(" (" + prjVersion + ")", "")));
            }

            String resultPrjId = (String) result.get("prjId");

            try {
                History h = new History();
                Project project = new Project();
                project.setPrjId(resultPrjId);
                h = projectService.work(project);
                h.setModifier(userInfo.getUserId());
                h.sethAction(CoConstDef.ACTION_CODE_INSERT);

                historyService.storeData(h);
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }

            try {
                String initMessage = "<p>Project Created via API</p>";
                if (!isEmpty(userComment)) {
                    initMessage += userComment;
                }

                CommentsHistory commentHisBean = new CommentsHistory();
                commentHisBean.setLoginUserName(userInfo.getUserId());
                commentHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_HIS);
                commentHisBean.setReferenceId(resultPrjId);
                commentHisBean.setContents(initMessage);
                commentHisBean.setStatus("created");
                commentService.registComment(commentHisBean);

                CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_CREATED);
                mailBean.setParamPrjId(resultPrjId);
                String _tempComment = avoidNull(CoCodeManager.getCodeExpString(CoConstDef.CD_MAIL_DEFAULT_CONTENTS, CoConstDef.CD_MAIL_TYPE_PROJECT_CREATED));
                userComment = avoidNull(userComment) + "<br />" + _tempComment;
                mailBean.setComment(userComment);
                mailBean.setLoginUserName(userInfo.getUserId());
                mailBean.setLoginUserRole(userInfo.getAuthority());
                CoMailManager.getInstance().sendMail(mailBean);
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }

        return new ResponseEntity<>(result, HttpStatus.OK);
    }

    @ApiOperation(
            value = "프로젝트 기본정보 수정",
            notes = "프로젝트 기본정보를 수정합니다.\n"
                    + "\n"
                    + "[별도 API로 처리되는 항목]\n"
                    + "- Model Information: updateModelList API\n"
                    + "- Edit Permission: addPrjEditor API\n"
                    + "- Security Person / Security Mail: Security 관련 API\n"
                    + "\n"
                    + "위 항목은 각 전용 API를 사용해 주세요.\n"
                    + "\n"
                    + "[응답 안내]\n"
                    + "- changed=true: 실제로 변경이 반영됨\n"
                    + "- changed=false: 요청은 성공했지만 변경사항 없음(no-change), history/comment/mail 발송은 반영되지 않습니다."
    )
    @ApiResponses({
            @ApiResponse(code = 200, message = "수정 성공", response = Map.class,
                    examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"prjId\":\"123\",\"before\":{\"prjName\":\"old-name\"},\"after\":{\"prjName\":\"new-name\"},\"changed\":true}"))),
            @ApiResponse(code = 200, message = "수정 성공(변경사항 없음)", response = Map.class,
                    examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"prjId\":\"123\",\"before\":{},\"after\":{},\"changed\":false,\"message\":\"No changes detected. History/comment/mail were skipped.\"}"))),
            @ApiResponse(code = 400, message = "잘못된 요청 - 유효하지 않은 파라미터 값", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Valid distribution type code is invalid.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}"))),
            @ApiResponse(code = 404, message = "프로젝트 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Project not found. Project ID: 123\"}")))
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_BY_ID})
    public ResponseEntity<Map<String, Object>> updateProjectBasicInfo(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project Id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Project Name", required = false) @RequestParam(required = false) String prjName,
            @ApiParam(value = "Project Version", required = false) @RequestParam(required = false) String prjVersion,
            @ApiParam(value = "Additional Information", required = false) @RequestParam(required = false) String additionalInformation,
            @ApiParam(value = "User Comment", required = false) @RequestParam(required = false) String userComment,
            @ApiParam(value = "Distribution Type (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String distributionType,
            @ApiParam(value = "OS Type (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String osType,
            @ApiParam(value = "OS Type etc", required = false) @RequestParam(required = false) String osTypeEtc,
            @ApiParam(value = "Distribution Site (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String distributionSite,
            @ApiParam(value = "Network Service (YES : Y, NO : N)", required = false, allowableValues = "Y,N") @RequestParam(required = false) String networkServerType,
            @ApiParam(value = "OSS Notice (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String noticeType,
            @ApiParam(value = "Notice Platform (Required only if OSS Notice is Platform-generated. Check input values at /api/v2/codes)", required = false) @RequestParam(required = false) String noticeTypeEtc,
            @ApiParam(value = "Priority (Check the input value with /api/v2/codes)", required = false) @RequestParam(required = false) String priority
    ) {
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_PROJECT_BY_ID, userInfo.getUserId(), prjId);
        Project beforeProject = projectService.getProjectBasicInfo(prjId);
        if (beforeProject == null) {
            throw new CProjectNotFoundException("Project not found. Project ID: " + prjId);
        }

        String role = userRole(userInfo);
        boolean isAdmin = "ROLE_ADMIN".equalsIgnoreCase(role);
        boolean isManager = "ROLE_MGR".equalsIgnoreCase(role);
        boolean isCompleteProject = CoConstDef.FLAG_YES.equalsIgnoreCase(avoidNull(beforeProject.getCompleteYn()));

        if (!isAdmin && !avoidNull(userInfo.getDivision()).equals(avoidNull(beforeProject.getDivision()))) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Division", prjId));
        }

        if (isManager && isCompleteProject) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        if (!isAdmin && !isManager && !apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        if (!hasAnyProjectUpdateParam(prjName, prjVersion, additionalInformation, distributionType, osType, osTypeEtc,
                distributionSite, networkServerType, noticeType, noticeTypeEtc, priority)) {
            return responseService.errorResponse(HttpStatus.BAD_REQUEST, "At least one updatable parameter is required.");
        }

        if (isAdmin && isCompleteProject && hasRestrictedUpdateParamForCompleteProject(prjName, distributionType, osType, osTypeEtc,
                distributionSite, networkServerType, noticeType, noticeTypeEtc, priority)) {
            throw new CProjectNotAvailableException(String.format("%s. Complete project can update only prjVersion and additionalInformation", prjId));
        }

        String updatedPrjName = beforeProject.getPrjName();
        if (prjName != null) {
            if (isEmpty(prjName)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Project name is required.");
            }
            updatedPrjName = prjName;
        }

        String updatedPrjVersion = prjVersion != null
                ? (StringUtils.isBlank(prjVersion) ? "" : prjVersion)
                : avoidNull(beforeProject.getPrjVersion(), "");
        String updatedAdditionalInformation = additionalInformation != null ? additionalInformation : avoidNull(beforeProject.getComment(), "");

        String updatedDistributionType = avoidNull(beforeProject.getDistributionType(), "");
        if (distributionType != null) {
            if (isEmpty(distributionType) || isEmpty(CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTION_TYPE, distributionType))) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Valid distribution type code is invalid.");
            }
            updatedDistributionType = distributionType;
        }

        String updatedOsType = avoidNull(beforeProject.getOsType(), "");
        String updatedOsTypeEtc = avoidNull(beforeProject.getOsTypeEtc(), "");
        String updatedDistributionSite = avoidNull(beforeProject.getDistributeTarget(), "");
        String updatedNetworkServerType = avoidNull(beforeProject.getNetworkServerType(), "");
        String updatedNoticeType = avoidNull(beforeProject.getNoticeType(), CoConstDef.CD_DTL_NOTICE_TYPE_GENERAL);
        String updatedNoticeTypeEtc = avoidNull(beforeProject.getNoticeTypeEtc(), "");
        String updatedPriority = avoidNull(beforeProject.getPriority(), "");
        boolean shouldUpdateNotice = false;

        if (osType != null) {
            if (isEmpty(CoCodeManager.getCodeString(CoConstDef.CD_OS_TYPE, osType))) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Valid OS type code is required.");
            }
            updatedOsType = osType;
        }
        if (osTypeEtc != null) {
            updatedOsTypeEtc = osTypeEtc;
        }
        if (distributionSite != null) {
            if (isEmpty(distributionSite) || isEmpty(CoCodeManager.getCodeString(CoConstDef.CD_DISTRIBUTE_CODE, distributionSite))) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Valid distribution site type code is invalid.");
            }
            updatedDistributionSite = distributionSite;
        }
        if (networkServerType != null) {
            if (!CoConstDef.FLAG_YES.equals(networkServerType) && !CoConstDef.FLAG_NO.equals(networkServerType)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST,
                        String.format("Network server type parameter must be either %s or %s.", CoConstDef.FLAG_YES, CoConstDef.FLAG_NO));
            }
            updatedNetworkServerType = networkServerType;
        }
        if (noticeType != null) {
            shouldUpdateNotice = true;
            if (isEmpty(noticeType) || !CoCodeManager.checkValidCodeDtl(CoConstDef.CD_NOTICE_TYPE, noticeType)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Notice type code is invalid.");
            }
            updatedNoticeType = noticeType;
            if (!CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(noticeType)) {
                updatedNoticeTypeEtc = "";
            }
        }
        if (noticeTypeEtc != null) {
            shouldUpdateNotice = true;
            if (isEmpty(noticeTypeEtc)) {
                updatedNoticeTypeEtc = "";
            } else if (!CoCodeManager.checkValidCodeDtl(CoConstDef.CD_PLATFORM_GENERATED, noticeTypeEtc)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "noticeTypeEtc code is invalid.");
            } else {
                updatedNoticeType = CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED;
                updatedNoticeTypeEtc = noticeTypeEtc;
            }
        }
        if (CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(updatedNoticeType) && isEmpty(updatedNoticeTypeEtc)) {
            return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Must select 'noticeTypeEtc' code for Platform-generated type");
        }
        if (priority != null) {
            if (isEmpty(priority) || isEmpty(CoCodeManager.getCodeString(CoConstDef.CD_PROJECT_PRIORITY, priority))) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Priority code is invalid");
            }
            updatedPriority = priority;
        }

        Map<String, Object> updateParam = new HashMap<>();
        updateParam.put("prjId", prjId);
        updateParam.put("loginUserName", userInfo.getUserId());
        if (prjName != null) {
            updateParam.put("prjName", updatedPrjName);
        }
        if (prjVersion != null) {
            updateParam.put("prjVersion", updatedPrjVersion);
        }
        if (distributionType != null) {
            updateParam.put("distributionType", updatedDistributionType);
        }
        if (additionalInformation != null) {
            updateParam.put("comment", updatedAdditionalInformation);
        }
        if (networkServerType != null) {
            updateParam.put("networkServerType", updatedNetworkServerType);
        }
        if (osType != null) {
            updateParam.put("osType", updatedOsType);
        }
        if (osTypeEtc != null) {
            updateParam.put("osTypeEtc", updatedOsTypeEtc);
        }
        if (distributionSite != null) {
            updateParam.put("distributionSite", updatedDistributionSite);
        }
        if (priority != null) {
            updateParam.put("priority", updatedPriority);
        }

        Map<String, Object> noticeMap = null;
        if (shouldUpdateNotice) {
            noticeMap = new HashMap<>();
            noticeMap.put("prjId", prjId);
            noticeMap.put("noticeType", updatedNoticeType);
            noticeMap.put("noticeTypeEtc", updatedNoticeTypeEtc);
        }

        int updatedCount = apiProjectService.updateProjectBasicInfoAndNotice(updateParam, noticeMap);
        if (updatedCount == 0) {
            throw new CProjectNotFoundException("Project not found. Project ID: " + prjId);
        }

        Map<String, Object> beforeMap = new LinkedHashMap<>();
        Map<String, Object> afterMap = new LinkedHashMap<>();

        if (prjName != null) {
            addChangedField(beforeMap, afterMap, "prjName", beforeProject.getPrjName(), updatedPrjName);
        }
        if (prjVersion != null) {
            addChangedField(beforeMap, afterMap, "prjVersion", beforeProject.getPrjVersion(), updatedPrjVersion);
        }
        if (additionalInformation != null) {
            addChangedField(beforeMap, afterMap, "additionalInformation", beforeProject.getComment(), updatedAdditionalInformation);
        }
        if (distributionType != null) {
            addChangedField(beforeMap, afterMap, "distributionType", beforeProject.getDistributionType(), updatedDistributionType);
        }
        if (osType != null) {
            addChangedField(beforeMap, afterMap, "osType", beforeProject.getOsType(), updatedOsType);
        }
        if (osTypeEtc != null) {
            addChangedField(beforeMap, afterMap, "osTypeEtc", beforeProject.getOsTypeEtc(), updatedOsTypeEtc);
        }
        if (distributionSite != null) {
            addChangedField(beforeMap, afterMap, "distributionSite", beforeProject.getDistributeTarget(), updatedDistributionSite);
        }
        if (networkServerType != null) {
            addChangedField(beforeMap, afterMap, "networkServerType", beforeProject.getNetworkServerType(), updatedNetworkServerType);
        }
        if (noticeType != null || noticeTypeEtc != null) {
            addChangedField(beforeMap, afterMap, "noticeType", beforeProject.getNoticeType(), updatedNoticeType);
            addChangedField(beforeMap, afterMap, "noticeTypeEtc", beforeProject.getNoticeTypeEtc(), updatedNoticeTypeEtc);
        }
        if (priority != null) {
            addChangedField(beforeMap, afterMap, "priority", beforeProject.getPriority(), updatedPriority);
        }

        Map<String, Object> resultMap = new LinkedHashMap<>();
        resultMap.put("prjId", prjId);
        resultMap.put("before", beforeMap);
        resultMap.put("after", afterMap);
        boolean hasChanged = !beforeMap.isEmpty();
        resultMap.put("changed", hasChanged);

        if (!hasChanged) {
            resultMap.put("message", "No changes detected. History/comment/mail were skipped.");
            return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }

        try {
            History h = new History();
            Project project = new Project();
            project.setPrjId(prjId);
            h = projectService.work(project);
            h.sethAction(CoConstDef.ACTION_CODE_UPDATE);
            h.setModifier(userInfo.getUserId());
            historyService.storeData(h);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }

        try {
            CommentsHistory commHisBean = new CommentsHistory();
            commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_HIS);
            commHisBean.setReferenceId(prjId);
            commHisBean.setLoginUserName(userInfo.getUserId());
            commHisBean.setContents(makeApiProjectUpdateComment(beforeMap, afterMap, userComment));
            commHisBean.setStatus("Changed");
            commentService.registComment(commHisBean);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }

        try {
            Project afterProject = projectService.getProjectBasicInfo(prjId);
            CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_CHANGED);
            mailBean.setParamPrjId(prjId);
            mailBean.setCompareDataBefore(beforeProject);
            mailBean.setCompareDataAfter(afterProject);
            mailBean.setComment(userComment);
            mailBean.setLoginUserName(userInfo.getUserId());
            mailBean.setLoginUserRole(userInfo.getAuthority());
            CoMailManager.getInstance().sendMail(mailBean);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }

        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }


    @ApiOperation(value = "프로젝트 SBOM 파일 다운로드", notes = "프로젝트 BOM을 스프레드시트 파일로 생성하여 다운로드합니다. saveFlag가 Y이면 생성 결과를 프로젝트에 저장합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "파일 다운로드 성공", response = FileSystemResource.class),
            @ApiResponse(code = 400, message = "잘못된 요청 - 필수 format 누락 또는 허용값 오류", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"error\":\"Bad Request\",\"message\":\"'format' parameter is missing or misspelled\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}")))
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_BOM_DOWNLOAD})
    public ResponseEntity<FileSystemResource> getPrjBomDownload(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Save Flag (YES : Y, NO : N)", allowableValues = "Y,N")
            @ValuesAllowed(propName = "saveFlag", values = {"Y", "N"}) @RequestParam(required = false, defaultValue = "Y") String saveFlag,
            @ApiParam(value = "Format", allowableValues = "Spreadsheet")
            @ValuesAllowed(propName = "format", values = {"Spreadsheet"}) @RequestParam String format) throws Exception {
        return getPrjBomDownloadInternal(authorization, prjId, saveFlag, format,
                APIV2.FOSSLIGHT_API_PROJECT_BOM_DOWNLOAD);
    }

    @ApiOperation(value = "프로젝트 BOM 파일 다운로드 (Deprecated)", notes = "이전 경로입니다. /projects/{id}/sbom/file 사용을 권장합니다.", hidden = true)
    @ApiResponses({
            @ApiResponse(code = 200, message = "파일 다운로드 성공", response = FileSystemResource.class),
            @ApiResponse(code = 400, message = "잘못된 요청", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The parameter is invalid.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}"))),
            
    })
    @GetMapping(value = {"/projects/{id}/bom/file"})
    public ResponseEntity<FileSystemResource> getPrjBomDownloadDeprecated(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Save Flag (YES : Y, NO : N)", allowableValues = "Y,N")
            @ValuesAllowed(propName = "saveFlag", values = {"Y", "N"}) @RequestParam(required = false, defaultValue = "Y") String saveFlag,
            @ApiParam(value = "Format", allowableValues = "Spreadsheet")
            @ValuesAllowed(propName = "format", values = {"Spreadsheet"}) @RequestParam String format) throws Exception {
        return getPrjBomDownloadInternal(authorization, prjId, saveFlag, format,
                "/projects/{id}/bom/file");
    }

    private ResponseEntity<FileSystemResource> getPrjBomDownloadInternal(String authorization, String prjId,
                                                                          String saveFlag, String format,
                                                                          String apiPath) throws Exception {
        // 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                apiPath, userInfo.getUserId(), prjId);
        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(prjId);
        }

        String downloadId = "";
        T2File fileInfo = new T2File();
        String type = "";

        if (CoConstDef.FLAG_YES.equals(saveFlag)) {
            apiProjectService.registBom(prjId, saveFlag, userInfo.getUserId());
            projectService.updateSecurityDataForProject(prjId);
        }

        Project project = new Project();
        project.setPrjId(prjId);
        Project projectMaster = projectService.getProjectDetail(project);

        if (projectMaster.getNoticeType().equals(CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED)) {
            type = "binAndroidBom";
        } else {
            type = "bom";
        }
        downloadId = ExcelDownLoadUtil.getExcelDownloadId(type, prjId, RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX);
        fileInfo = fileService.selectFileInfo(downloadId);

        return excelToResponseEntity(fileInfo.getLogiPath() + fileInfo.getLogiNm(), fileInfo.getOrigNm());
    }

    @ApiOperation(value = "프로젝트 SBOM JSON 조회", notes = "프로젝트 BOM을 OSS 이름별 JSON으로 반환합니다. saveFlag가 Y이면 생성 결과를 프로젝트에 저장합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "조회 성공. 프로젝트가 조회되지 않으면 빈 객체 반환", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = ProjectApiExampleConstants.PROJECT_SBOM_JSON_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 400, message = "잘못된 요청 - saveFlag 허용값 오류", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"getPrjBomAsJson.saveFlag: Input value='X'. 'saveFlag' field value should be from list of [Y, N]\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}"))),
            
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_BOM_JSON})
    public ResponseEntity<Map<String, Object>> getPrjBomAsJson(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Save Flag (YES : Y, NO : N)", allowableValues = "Y,N")
            @ValuesAllowed(propName = "saveFlag", values = {"Y", "N"}) @RequestParam(required = false) String saveFlag) {
        return getPrjBomAsJsonInternal(authorization, prjId, saveFlag,
                APIV2.FOSSLIGHT_API_PROJECT_BOM_JSON);
    }

    @ApiOperation(value = "프로젝트 BOM JSON 조회 (Deprecated)", notes = "이전 경로입니다. /projects/{id}/sbom/json-data 사용을 권장합니다.", hidden = true)
    @ApiResponses({
            @ApiResponse(code = 200, message = "조회 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = ProjectApiExampleConstants.PROJECT_SBOM_JSON_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 400, message = "잘못된 요청", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The parameter is invalid.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}"))),
            
    })
    @GetMapping(value = {"/projects/{id}/bom/json-data"})
    public ResponseEntity<Map<String, Object>> getPrjBomAsJsonDeprecated(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Save Flag (YES : Y, NO : N)", allowableValues = "Y,N")
            @ValuesAllowed(propName = "saveFlag", values = {"Y", "N"}) @RequestParam(required = false) String saveFlag) {
        return getPrjBomAsJsonInternal(authorization, prjId, saveFlag, "/projects/{id}/bom/json-data");
    }

    private ResponseEntity<Map<String, Object>> getPrjBomAsJsonInternal(String authorization, String prjId,
                                                                         String saveFlag, String apiPath) {
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                apiPath, userInfo.getUserId(), prjId);
        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(prjId);
        }

        Map<String, Object> resultMap = new HashMap<String, Object>();

        List<String> prjIdList = new ArrayList<String>();
        prjIdList.add(prjId);

        Map<String, Object> paramMap = new HashMap<String, Object>();
        paramMap.put("userId", userInfo.getUserId());
        paramMap.put("userRole", userRole(userInfo));
        paramMap.put("prjId", prjIdList);
        paramMap.put("distributionType", "normal");

        boolean searchFlag = apiProjectService.existProjectCnt(paramMap);

        if (searchFlag) {
            resultMap = apiProjectService.getBomExportJson(prjId);
            if (CoConstDef.FLAG_YES.equals(saveFlag)) {
                apiProjectService.registBom(prjId, saveFlag, userInfo.getUserId());
                projectService.updateSecurityDataForProject(prjId);
            }
        }
        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @ApiOperation(value = "프로젝트 SBOM 비교", notes = "두 프로젝트의 BOM을 비교하여 추가·삭제·변경 항목을 contents에 반환합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "비교 성공. 같은 프로젝트이면 status가 same", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = ProjectApiExampleConstants.PROJECT_SBOM_COMPARE_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 400, message = "비교할 BOM 데이터 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The parameter is invalid.\"}"))),
            
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_BOM_COMPARE})
    public ResponseEntity<Map<String, Object>> getPrjBomCompare(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Before Project id", required = true) @PathVariable(name = "id", required = true) String beforePrjId,
            @ApiParam(value = "After Project id", required = true) @PathVariable(name = "compareId", required = true) String afterPrjId) {
        return getPrjBomCompareInternal(authorization, beforePrjId, afterPrjId, APIV2.FOSSLIGHT_API_PROJECT_BOM_COMPARE);
    }

    @ApiOperation(value = "프로젝트 BOM 비교 (Deprecated)", notes = "이전 경로입니다. /projects/{id}/sbom/compare-with/{compareId} 사용을 권장합니다.", hidden = true)
    @ApiResponses({
            @ApiResponse(code = 200, message = "비교 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = ProjectApiExampleConstants.PROJECT_SBOM_COMPARE_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 400, message = "비교할 BOM 데이터 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The parameter is invalid.\"}")))
    })
    @GetMapping(value = {"/projects/{id}/bom/compare-with/{compareId}"})
    public ResponseEntity<Map<String, Object>> getPrjBomCompareDeprecated(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Before Project id", required = true) @PathVariable(name = "id", required = true) String beforePrjId,
            @ApiParam(value = "After Project id", required = true) @PathVariable(name = "compareId", required = true) String afterPrjId) {
        return getPrjBomCompareInternal(authorization, beforePrjId, afterPrjId, "/projects/{id}/bom/compare-with/{compareId}");
    }

    private ResponseEntity<Map<String, Object>> getPrjBomCompareInternal(String authorization, String beforePrjId, String afterPrjId, String apiPath) {
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceId={} compareResourceId={}", apiPath, userInfo.getUserId(), beforePrjId, afterPrjId);
        
        Map<String, Object> resultMap = new HashMap<>();
        Map<String, Object> paramMap = new HashMap<>();

        if (!isEmpty(beforePrjId) && !isEmpty(afterPrjId) && beforePrjId.equals(afterPrjId)) {
        	paramMap.put("status", "same");
        	resultMap.put("contents", paramMap);
        	return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }
        
        Project beforePrjInfo = apiProjectService.getProjectBasicInfo(beforePrjId);
        if (beforePrjInfo == null) {
        	paramMap.put("message", getMessage("msg.common.id.not.exist" , new String[]{"PRJ-" + beforePrjId}));
        	resultMap.put("contents", paramMap);
        	return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }
        
        Project afterPrjInfo = apiProjectService.getProjectBasicInfo(afterPrjId);
        if (afterPrjInfo == null) {
        	paramMap.put("message", getMessage("msg.common.id.not.exist" , new String[]{"PRJ-" + afterPrjId}));
        	resultMap.put("contents", paramMap);
        	return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }
        
        List<String> prjIdList = new ArrayList<String>();
        prjIdList.add(beforePrjId);
        prjIdList.add(afterPrjId);
        paramMap.put("userId", userInfo.getUserId());
        paramMap.put("userRole", userRole(userInfo));
        paramMap.put("prjId", prjIdList);
        paramMap.put("distributionType", "normal");
 
        int records = apiProjectService.existProjectCntBomCompare(paramMap);
        if (records == 0) {
        	paramMap.clear();
            paramMap.put("message", "not exist project");
            resultMap.put("contents", paramMap);
            return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }
        
        try {
        	List<Map<String, Object>> beforeBomList = new ArrayList<>();
        	List<Map<String, Object>> afterBomList = new ArrayList<>();
        	
        	if (!CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(beforePrjInfo.getNoticeType())) {
        		beforeBomList = apiProjectService.getBomList(beforePrjId);
        	} else {
        		apiProjectService.getIdentificationGridList(beforePrjId, CoConstDef.CD_DTL_COMPONENT_ID_ANDROID, null, null, beforeBomList);
        		beforeBomList = apiProjectService.setMergeGridData(beforeBomList);
        	}
        	
        	if (!CoConstDef.CD_NOTICE_TYPE_PLATFORM_GENERATED.equals(afterPrjInfo.getNoticeType())) {
        		afterBomList = apiProjectService.getBomList(afterPrjId);
        	} else {
        		apiProjectService.getIdentificationGridList(afterPrjId, CoConstDef.CD_DTL_COMPONENT_ID_ANDROID, null, null, afterBomList);
        		afterBomList = apiProjectService.setMergeGridData(afterBomList);
        	}
        	
        	resultMap.put("contents", apiProjectService.getBomCompare(beforeBomList, afterBomList));
        	return new ResponseEntity<>(resultMap, HttpStatus.OK);
        } catch (Exception e) {
        	log.error(e.getMessage(), e);
        	paramMap.put("message", getMessage("msg.common.valid2"));
        	resultMap.put("contents", paramMap);
        	return new ResponseEntity<>(resultMap, HttpStatus.OK);
        }
    }

    @ApiOperation(value = "Identification 탭 초기화", notes = "지정한 dep, src, bin 또는 전체(all) OSS 컴포넌트 데이터를 삭제합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "초기화 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true}"))),
            @ApiResponse(code = 400, message = "잘못된 tab_name", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"identificationReset.tabName: Input value='invalid'. 'tabName' field value should be from list of [dep, src, bin, all]\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}"))),
            
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_IDENTIFICATION_RESET})
    public ResponseEntity<Map<String, Object>> identificationReset(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Upload Target Tab Name (Valid Input: dep, src, bin, all)", required = true, allowableValues = "dep, src, bin, all")
            @ValuesAllowed(propName = "tabName", values = {"dep", "src", "bin", "all"}) @PathVariable(name = "tab_name") String tabName
    ) {
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={} contextTab={}",
                APIV2.FOSSLIGHT_API_IDENTIFICATION_RESET, userInfo.getUserId(), prjId, tabName);
        Map<String, Object> resultMap = new HashMap<String, Object>(); // 성공, 실패에 대한 정보를 return하기 위한 map;

        if (!apiProjectService.checkUserAvailableToEditProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        tabName = tabName.toUpperCase();

        Type collectionType2 = new TypeToken<List<ProjectIdentification>>() {
        }.getType();
        List<ProjectIdentification> ossComponents = new ArrayList<ProjectIdentification>();
        ossComponents = (List<ProjectIdentification>) fromJson("[]", collectionType2);
        List<List<ProjectIdentification>> ossComponentsLicense = CommonFunction.setOssComponentLicense(ossComponents);

        Map<String, Object> remakeComponentsMap = CommonFunction.remakeMutiLicenseComponents(ossComponents, ossComponentsLicense);
        ossComponents = (List<ProjectIdentification>) remakeComponentsMap.get("mainList");
        ossComponentsLicense = (List<List<ProjectIdentification>>) remakeComponentsMap.get("subList");

        Project project = new Project();
        project.setPrjId(prjId);
        Project projectMaster = projectService.getProjectDetail(project);

        switch (tabName) {
            case "ALL":
                HashMap<String, Object> resetUploadParam = new HashMap<>();
                resetUploadParam.put("prjId", prjId);
                resetUploadParam.put("reset", CoConstDef.FLAG_YES);
                Project uploadListProject = new Project();
                uploadListProject.setPrjId(prjId);
                uploadListProject.setReferenceDiv(CoConstDef.CD_DTL_COMPONENT_ID_BOM);
                Map<String, Object> uploadList = projectService.getIdentificationAddList(uploadListProject);
                List<String> uploadItems = new ArrayList<>();
                Object uploadRows = uploadList.get("rows");
                if (uploadRows instanceof List<?>) {
                    for (Object uploadRow : (List<?>) uploadRows) {
                        if (uploadRow instanceof Map<?, ?>) {
                            Object itemId = ((Map<?, ?>) uploadRow).get("id");
                            if (itemId == null) {
                                itemId = ((Map<?, ?>) uploadRow).get("item");
                            }
                            if (itemId != null) {
                                uploadItems.add(String.valueOf(itemId));
                            }
                        }
                    }
                }
                resetUploadParam.put("items", uploadItems);
                projectService.deleteIdentificationUploadFile(resetUploadParam);
                projectService.deleteIdentificationUploadSearchData(resetUploadParam);
                apiProjectService.processResetTab("DEP", projectMaster, ossComponents, ossComponentsLicense);
                apiProjectService.processResetTab("SRC", projectMaster, ossComponents, ossComponentsLicense);
                apiProjectService.processResetTab("BIN", projectMaster, ossComponents, ossComponentsLicense);
                break;
            case "DEP":
            case "SRC":
            case "BIN":
                apiProjectService.processResetTab(tabName, projectMaster, ossComponents, ossComponentsLicense);
                break;
        }
        apiProjectService.registBom(prjId, CoConstDef.FLAG_YES, userInfo.getUserId());
        projectService.updateSecurityDataForProject(prjId);
        resultMap.put("success", true);
        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @SuppressWarnings("unchecked")
    @ApiOperation(
            value = "다중 시트 Identification OSS Report 업로드",
            notes = "### Multi-sheet OSS Report Upload\n\n" +
                    "단일 엑셀 파일에서 여러 시트를 읽어 dep/src/bin 탭의 OSS 컴포넌트를 한번에 등록합니다.\n\n" +
                    "#### 요청 파라미터\n\n" +
                    "* **ossReport** - 업로드할 엑셀 파일 (dep, src, bin 시트 포함)\n" +
                    "  - 지원 형식: .xlsx, .xls, .csv 등 리포트 파일 및 CycloneDX, SPDX 양식\n" +
                    "  - 최대 용량: 15MB\n" +
                    "  - 각 시트에는 OSS 이름, 버전, 라이선스 등의 컬럼 포함\n\n" +
                    "* **tabSheetMapping** - 탭과 시트명 매핑 JSON (필수)\n" +
                    "  - 형식: `{\"탭명\": [\"시트명1\", \"시트명2\", ...]}`\n" +
                    "  - 탭명 허용값: `src`, `dep`, `bin` (소문자)\n" +
                    "  - 로드하지 않을 탭은 JSON에서 생략하면 됨 (예: src만 로드 → `{\"src\":[\"시트명\"]}`)\n" +
                    "  - CycloneDX, SPDX 형식의 경우 시트명이 고정되어 있음: `PACKAGE INFO`, `PER FILE INFO`\n" +
                    "  - 예시 1 (FOSSLight Report): `{\"src\":[\"SRC_FL_Source\"],\"dep\":[\"DEP_FL_Dependency\"],\"bin\":[\"BIN_FL_Binary\"]}`\n" +
                    "  - 예시 2 (CycloneDX, SPDX): `{\"dep\" : [\"PACKAGE INFO\"], \"src\": [\"PER FILE INFO\"]}`\n\n" +
                    "* **comment** - 업로드 시 추가 설명 (선택)\n\n" +
                    "* **id** - Report파일을 업로드할 Project ID\n\n"
    )
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "성공",
                    response = Map.class,
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"success\":true,\"uploaded\":[{\"sheet_name\":\"SRC_FL_Source\",\"count\":2,\"tab\":\"SRC\"},{\"sheet_name\":\"DEP_FL_Dependency\",\"count\":1,\"tab\":\"DEP\"}],\"error\":[{\"name\":\"BIN_FL_Binary\",\"reason\":\"'BIN_FL_Binary' sheet not found in the uploaded file.\",\"tab\":\"BIN\"}]}"))
            ),
            @ApiResponse(
                    code = 400,
                    message = "파일·매핑·시트 데이터 오류\n\n" +
                            "**가능한 오류 메시지:**\n\n" +
                            "* `ossReport is required.` - 파일이 업로드되지 않음\n" +
                            "* 지원하지 않는 파일 확장자 메시지\n" +
                            "* `Invalid tabSheetMapping JSON format.` - JSON 형식이 잘못됨\n" +
                            "* `tabSheetMapping is required and must not be empty.` - tabSheetMapping이 비어있음\n" +
                            "* `Invalid tab name in tabSheetMapping: {tab} (allowed: dep, src, bin)` - 지원하지 않는 탭명\n" +
                            "* `Tab '{tab}' cannot have an empty sheet list. Either provide sheet names or omit this tab from the request.` - 탭에 시트명이 없음\n" +
                            "* `File information not found.` - 파일 저장 실패\n" +
                            "* `'{sheet}' sheet not found in the uploaded file.` - 시트를 찾을 수 없음\n" +
                            "* 시트 읽기 중 생성된 상세 오류 메시지\n",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json",
                            value = "{\"message\":\"ossReport is required.\"}"))
            ),
            @ApiResponse(
                    code = 413,
                    message = "파일 크기 초과",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json",
                            value = "{\"message\":\"File size exceeded. (Max size: 15MB for oss report, 4GB for packaging file)\"}"))
            ),
           
            @ApiResponse(
                    code = 403,
                    message = "프로젝트 수정 권한 없음",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}"))
            )
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_UPLOAD_OSS_REPORT}, consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> uploadReport(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "OSS Report (one excel file containing dep/src/bin sheets)", required = true) @RequestPart(required = true) MultipartFile ossReport,
            @ApiParam(value = "Comment") @RequestParam(name = "comment", required = false) String comment,
            @ApiParam(
                    value = "Tab to Sheet Names mapping JSON\n" +
                            "(Example: {\"src\":[\"SRC_FL_Source\"],\"dep\":[\"DEP_FL_Dependency\"],\"bin\":[\"BIN_FL_Binary\"]})",
                    required = true
            )
            @RequestParam(required = true) String tabSheetMapping) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_UPLOAD_OSS_REPORT, userInfo.getUserId(), prjId);
        Map<String, Object> resultMap = new HashMap<String, Object>();

        if (!apiProjectService.checkUserAvailableToEditProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        // 1. Parse tabSheetMapping JSON
        Map<String, List<String>> tabSheetMap = null;
            try {
                Type mapType = new TypeToken<Map<String, List<String>>>() {
                }.getType();
                tabSheetMap = (Map<String, List<String>>) fromJson(tabSheetMapping, mapType);
            } catch (Exception e) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Invalid tabSheetMapping JSON format.");
            }

            if (MapUtils.isEmpty(tabSheetMap)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "tabSheetMapping is required and must not be empty.");
            }

            // Validate tab keys
            for (String tab : tabSheetMap.keySet()) {
                if (!"dep".equalsIgnoreCase(tab) && !"src".equalsIgnoreCase(tab) && !"bin".equalsIgnoreCase(tab)) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Invalid tab name in tabSheetMapping: " + tab + " (allowed: dep, src, bin)");
                }
                if (CollectionUtils.isEmpty(tabSheetMap.get(tab))) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST,
                            "Tab '" + tab + "' cannot have an empty sheet list. Either provide sheet names or omit this tab from the request.");
                }
            }

            // 2. Validate uploaded file
            if (ossReport == null) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "ossReport is required.");
            }
            String originalFilename = ossReport.getOriginalFilename();
            int extensionIndex = originalFilename == null ? -1 : originalFilename.lastIndexOf('.');
            String fileExtension = extensionIndex > -1 ? StringUtils.lowerCase(originalFilename.substring(extensionIndex + 1)) : "";
            if (!projectService.isAllowedProjectReportExtension(fileExtension)) {
                List<String> fileExtList = projectService.getAllowedProjectReportExtensions();
                String msg = getMessage("msg.project.packaging.upload.fileextension", new String[]{String.join(",", fileExtList)});
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, msg);
            }
            if (CoConstDef.CD_XLSX_UPLOAD_FILE_SIZE_LIMIT <= ossReport.getSize()) {
                return responseService.errorResponse(HttpStatus.PAYLOAD_TOO_LARGE, CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, CoConstDef.CD_OPEN_API_FILE_SIZEOVER_MESSAGE));
            }

            // 3. Distribution type check
            Map<String, Object> paramMap = new HashMap<>();
            List<String> prjIdList = new ArrayList<String>();
            prjIdList.add(prjId);
            paramMap.put("prjId", prjIdList);
            paramMap.put("distributionType", "normal");

            try {
                boolean checkDistributionTypeFlag = apiProjectService.checkDistributionType(paramMap);
                if (!checkDistributionTypeFlag) {
                    return responseService.errorResponse(HttpStatus.BAD_REQUEST, CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, CoConstDef.CD_OPEN_API_UPLOAD_TARGET_ERROR_MESSAGE) + " Check Project Distribution Type");
                }
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }

            // 4. Upload file (reuse old file id if any)
            // UI와 동일하게: 프로젝트의 현재 FILE_ID를 재사용하거나 새로 생성
            String oldFileId = "";
            Project prjInfo = apiProjectService.selectProjectMaster(prjId);
            
            // UI와 동일한 방식: IDENTIFICATION_CSV_FILE_ID (모든 탭이 공유하는 FILE_ID)
            String identificationCsvFileId = prjInfo.getIdentificationCsvFileId();
            if (!isEmpty(identificationCsvFileId)) {
                oldFileId = identificationCsvFileId;
            }

            UploadFile uploadFile;
            if (!isEmpty(oldFileId)) {
                uploadFile = apiFileService.uploadFileWithCreator(ossReport, userInfo.getUserId(), oldFileId);
            } else {
                uploadFile = apiFileService.uploadFileWithCreator(ossReport, userInfo.getUserId(), null);
            }

            if (uploadFile == null) {
                resultMap.put(KEY_ERROR_MESSAGE, FILE_INFORMATION_NOT_FOUND_MESSAGE);
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, (String) resultMap.get(KEY_ERROR_MESSAGE));
            }

            String registFileId = uploadFile.getRegistFileId();
            if (!uploadFile.isUploadSucc()) {
                String uploadErrorMessage = isEmpty(uploadFile.getComments()) ? "Failed to upload report file." : uploadFile.getComments();
                log.warn("Report upload failed before sheet processing. projectId={}, fileId={}, errorCode={}",
                        prjId, registFileId, uploadFile.getUploadErrorCode());
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, uploadErrorMessage);
            }
            if (isEmpty(registFileId)) {
                log.error("Report upload returned empty fileId. projectId={}, registSeq={}", prjId, uploadFile.getRegistSeq());
                return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, FILE_INFORMATION_NOT_FOUND_MESSAGE);
            }

            T2File registFile = fileService.selectFileInfoById(registFileId);
            if (registFile == null) {
                log.error("Uploaded report metadata not found. projectId={}, fileId={}, registSeq={}, uploadSucc={}, uploadErrorCode={}",
                        prjId, registFileId, uploadFile.getRegistSeq(), uploadFile.isUploadSucc(), uploadFile.getUploadErrorCode());
                return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, FILE_INFORMATION_NOT_FOUND_MESSAGE);
            }

            String uploadFileSeq = registFile.getFileSeq();
            String uploadFileNm = registFile.getOrigNm();

            List<Map<String, Object>> uploadedList = new ArrayList<>();
            List<Map<String, Object>> errorList = new ArrayList<>();

            // 5. Save sheet data with sheet name
            Map<String, List<OssComponents>> reportDataMap = new HashMap<>();
            Map<String, String> errMsgListMap = new HashMap<>();

            for (Map.Entry<String, List<String>> entry : tabSheetMap.entrySet()) {
                String tabName = entry.getKey().toUpperCase();
                List<String> targetSheetNames = entry.getValue();

//                int sheetIdx = 0;
//                int targetSheetCount = targetSheetNames.size();
                for (String targetSheetName : targetSheetNames) {
                    if (isEmpty(targetSheetName.trim())) {
                        continue;
                    }

                    // get sheet numbers that match the sheet name (exact match)
                    List<UploadFile> list = new ArrayList<UploadFile>();
                    list.add(uploadFile);
                    String[] sheetNumberArray = ArrayUtils.EMPTY_STRING_ARRAY;
                    try {
                        List<Object> excelSheets = ExcelUtil.getSheetNames(list, CommonFunction.emptyCheckProperty("upload.path", "/upload"));
                        for (Object obj : excelSheets) {
                            Map<String, Object> sheetMap = (Map<String, Object>) obj;
                            if (sheetMap.containsKey("name")
                                    && sheetMap.get("name") instanceof String
                                    && targetSheetName.trim().equalsIgnoreCase(((String) sheetMap.get("name")).trim())) {
                                sheetNumberArray = new String[]{(String) sheetMap.get("no")};
                                break;
                            }
                        }
                        if (sheetNumberArray.length == 0) {
                            errMsgListMap.put(targetSheetName, "'" + targetSheetName.trim() + "' sheet not found in the uploaded file.");
                            continue;
                        }
                        Map<String, Object> sheetDataResult = apiProjectService.getSheetOriginalData(uploadFile, tabName, sheetNumberArray, true);


                        String errMsg = "";
                        String errorMessage = (String) sheetDataResult.get(KEY_ERROR_MESSAGE);
                        if (!isEmpty(errorMessage)) {
                            errMsg += errorMessage;
                        }
                        String emptyErrMsg = (String) sheetDataResult.get("emptyErrMsg");
                        if (!isEmpty(emptyErrMsg)) {
                            errMsg += emptyErrMsg;
                        }
                        if (!errMsg.isEmpty()) {
                            errMsgListMap.put(targetSheetName, errMsg);
                        } else {
                            reportDataMap.put(targetSheetName, (List<OssComponents>) sheetDataResult.get("reportData"));
                        }
                    } catch (Exception e) {
                        log.error(e.getMessage(), e);
                        errMsgListMap.put(targetSheetName, "Unexpected error occurred while reading the sheet '" + targetSheetName.trim() + "'.");
                    }

                }
            }

            boolean isDepLoaded = false;
            boolean isSrcLoaded = false;
            boolean isBinLoaded = false;

            int depComponentCount = 0;
            int srcComponentCount = 0;
            int binComponentCount = 0;

            List<ProjectIdentification> depOssComponents = new ArrayList<ProjectIdentification>();
            List<ProjectIdentification> srcOssComponents = new ArrayList<ProjectIdentification>();
            List<ProjectIdentification> binOssComponents = new ArrayList<ProjectIdentification>();
            List<String> versionChangedList = new ArrayList<>();

            // 6. Aggregate sheet data based on each tab
            for (Map.Entry<String, List<String>> entry : tabSheetMap.entrySet()) {
                String tabName = entry.getKey().toUpperCase();
                List<String> targetSheetNames = entry.getValue();

                if (MapUtils.isEmpty(reportDataMap)) {
                    //TODO: exception 처리
                }

                // loop all targetSheet in the tab
                for (String targetSheetName : targetSheetNames) {
                    if (isEmpty(targetSheetName.trim())) {
                        continue;
                    }
                    if (errMsgListMap.get(targetSheetName) != null) {
                        Map<String, Object> errorItem = new LinkedHashMap<>();
                        errorItem.put("name", targetSheetName.trim());
                        errorItem.put("reason", errMsgListMap.get(targetSheetName));
                        errorItem.put("tab", tabName);
                        errorList.add(errorItem);
                    }

                    int uploadedItemCount = 0;

                    if (tabName.toUpperCase().equals("DEP")) {
                        isDepLoaded = true;
                        Map<String, Object> gridDataMap = CommonFunction.makeGridDataFromReport(
                                null, null, null,
                                reportDataMap.get(targetSheetName), uploadFileSeq, "dep");

                        List<ProjectIdentification> reportData = (List<ProjectIdentification>) gridDataMap.get("mainData");
                        if (CollectionUtils.isNotEmpty(reportData)) {
                            for (ProjectIdentification oc : reportData) {
                                String comments = oc.getComments();
                                if (!isEmpty(comments)) {
                                    comments = comments + "\n";
                                }
                                comments += "(From " + uploadFileNm + ")";
                                oc.setComments(comments);
                                oc.setRefLoadedVal(uploadFileSeq);
                            }
                            uploadedItemCount = reportData.size();
                            depComponentCount += reportData.size();
                            depOssComponents.addAll(reportData);
                        }
                        if (MapUtils.isNotEmpty(gridDataMap) && gridDataMap.containsKey("versionChangedList")) {
                            if (versionChangedList == null) {
                                versionChangedList = new ArrayList<>();
                            }
                            versionChangedList.addAll((List<String>) gridDataMap.get("versionChangedList"));
                        }
                    } else if (tabName.toUpperCase().equals("SRC")) {
                        isSrcLoaded = true;
                        Map<String, Object> gridDataMap = CommonFunction.makeGridDataFromReport(
                                null, null, null,
                                reportDataMap.get(targetSheetName), uploadFileSeq, "src");

                        List<ProjectIdentification> reportData = (List<ProjectIdentification>) gridDataMap.get("mainData");
                        if (CollectionUtils.isNotEmpty(reportData)) {
                            for (ProjectIdentification oc : reportData) {
                                String comments = oc.getComments();
                                if (!isEmpty(comments)) {
                                    comments = comments + "\n";
                                }
                                comments += "(From " + uploadFileNm + ")";
                                oc.setComments(comments);
                                oc.setRefLoadedVal(uploadFileSeq);
                            }
                            uploadedItemCount = reportData.size();
                            srcComponentCount += reportData.size();
                            srcOssComponents.addAll(reportData);
                        }
                        if (MapUtils.isNotEmpty(gridDataMap) && gridDataMap.containsKey("versionChangedList")) {
                            if (versionChangedList == null) {
                                versionChangedList = new ArrayList<>();
                            }
                            versionChangedList.addAll((List<String>) gridDataMap.get("versionChangedList"));
                        }
                    } else if (tabName.toUpperCase().equals("BIN")) {
                        isBinLoaded = true;
                        Map<String, Object> gridDataMap = CommonFunction.makeGridDataFromReport(
                                null, null, null,
                                reportDataMap.get(targetSheetName), uploadFileSeq, "bin");

                        List<ProjectIdentification> reportData = (List<ProjectIdentification>) gridDataMap.get("mainData");
                        if (CollectionUtils.isNotEmpty(reportData)) {
                            for (ProjectIdentification oc : reportData) {
                                String comments = oc.getComments();
                                if (!isEmpty(comments)) {
                                    comments = comments + "\n";
                                }
                                comments += "(From " + uploadFileNm + ")";
                                oc.setComments(comments);
                                oc.setRefLoadedVal(uploadFileSeq);
                            }
                            uploadedItemCount = reportData.size();
                            binComponentCount += reportData.size();
                            binOssComponents.addAll(reportData);
                        }
                        if (MapUtils.isNotEmpty(gridDataMap) && gridDataMap.containsKey("versionChangedList")) {
                            if (versionChangedList == null) {
                                versionChangedList = new ArrayList<>();
                            }
                            versionChangedList.addAll((List<String>) gridDataMap.get("versionChangedList"));
                        }
                    }

                    if (reportDataMap.containsKey(targetSheetName)) {
                        Map<String, Object> uploadedItem = new LinkedHashMap<>();
                        uploadedItem.put("sheet_name", targetSheetName.trim());
                        uploadedItem.put("count", uploadedItemCount);
                        uploadedItem.put("tab", tabName);
                        uploadedList.add(uploadedItem);
                    }

                }
            }

            String versionChangedStr = "";
            if (versionChangedList != null) {
                versionChangedStr = "<b>The following open source version below has been changed to a registered version</b><br><br>";
                for (String s : versionChangedList) {
                    versionChangedStr += "<br>" + s;
                }
            }
            Project project = projectService.getProjectBasicInfo(prjId);
            project.setLoginUserName(userInfo.getUserId());
            project.setModifier(userInfo.getUserId());
            if (isDepLoaded) {
                // Prepend existing DEP components from DB so new data is appended
                List<ProjectIdentification> existingDep = new ArrayList<>();
                List<List<ProjectIdentification>> existingDepLicense = new ArrayList<>();
                apiProjectService.getIdentificationGridList(prjId, CoConstDef.CD_DTL_COMPONENT_ID_DEP, existingDep, existingDepLicense, null);
                existingDep.addAll(depOssComponents);
                depOssComponents = existingDep;

                List<List<ProjectIdentification>> ossComponentsLicense = CommonFunction.setOssComponentLicense(depOssComponents);
                Map<String, Object> remakeComponentsMap = CommonFunction.remakeMutiLicenseComponents(depOssComponents, ossComponentsLicense);
                depOssComponents = (List<ProjectIdentification>) remakeComponentsMap.get("mainList");
                ossComponentsLicense = (List<List<ProjectIdentification>>) remakeComponentsMap.get("subList");
                projectService.registCommentWithNickNameValid(prjId, depOssComponents, ossComponentsLicense, CoConstDef.CD_DTL_COMPONENT_ID_DEP, userInfo.getUserId());
                try {
                    projectService.registDepOss(depOssComponents, ossComponentsLicense, project, true);
                } catch (CannotAcquireLockException e) {
                    log.error("Lock timeout while saving DEP report data. projectId={}, fileId={}", prjId, registFileId, e);
                    return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR,
                            "Report upload could not be completed because related OSS data is locked. Please retry the upload.");
                }
            }
            if (isSrcLoaded) {
                // Prepend existing SRC components from DB so new data is appended
                List<ProjectIdentification> existingSrc = new ArrayList<>();
                List<List<ProjectIdentification>> existingSrcLicense = new ArrayList<>();
                apiProjectService.getIdentificationGridList(prjId, CoConstDef.CD_DTL_COMPONENT_ID_SRC, existingSrc, existingSrcLicense, null);
                existingSrc.addAll(srcOssComponents);
                srcOssComponents = existingSrc;

                List<List<ProjectIdentification>> ossComponentsLicense = CommonFunction.setOssComponentLicense(srcOssComponents);
                Map<String, Object> remakeComponentsMap = CommonFunction.remakeMutiLicenseComponents(srcOssComponents, ossComponentsLicense);
                srcOssComponents = (List<ProjectIdentification>) remakeComponentsMap.get("mainList");
                ossComponentsLicense = (List<List<ProjectIdentification>>) remakeComponentsMap.get("subList");
                projectService.registCommentWithNickNameValid(prjId, srcOssComponents, ossComponentsLicense, CoConstDef.CD_DTL_COMPONENT_ID_SRC, userInfo.getUserId());
                try {
                    projectService.registSrcOss(srcOssComponents, ossComponentsLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_SRC, true);
                } catch (CannotAcquireLockException e) {
                    log.error("Lock timeout while saving SRC report data. projectId={}, fileId={}", prjId, registFileId, e);
                    return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR,
                            "Report upload could not be completed because related OSS data is locked. Please retry the upload.");
                }
            }
            if (isBinLoaded) {
                // Prepend existing BIN components from DB so new data is appended
                List<ProjectIdentification> existingBin = new ArrayList<>();
                List<List<ProjectIdentification>> existingBinLicense = new ArrayList<>();
                apiProjectService.getIdentificationGridList(prjId, CoConstDef.CD_DTL_COMPONENT_ID_BIN, existingBin, existingBinLicense, null);
                existingBin.addAll(binOssComponents);
                binOssComponents = existingBin;

                List<List<ProjectIdentification>> ossComponentsLicense = CommonFunction.setOssComponentLicense(binOssComponents);
                Map<String, Object> remakeComponentsMap = CommonFunction.remakeMutiLicenseComponents(binOssComponents, ossComponentsLicense);
                binOssComponents = (List<ProjectIdentification>) remakeComponentsMap.get("mainList");
                ossComponentsLicense = (List<List<ProjectIdentification>>) remakeComponentsMap.get("subList");
                projectService.registCommentWithNickNameValid(prjId, binOssComponents, ossComponentsLicense, CoConstDef.CD_DTL_COMPONENT_ID_BIN, userInfo.getUserId());
                try {
                    projectService.registSrcOss(binOssComponents, ossComponentsLicense, project, CoConstDef.CD_DTL_COMPONENT_ID_BIN, true);
                } catch (CannotAcquireLockException e) {
                    log.error("Lock timeout while saving BIN report data. projectId={}, fileId={}", prjId, registFileId, e);
                    return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR,
                            "Report upload could not be completed because related OSS data is locked. Please retry the upload.");
                }
            }
            if (registFile != null) {
                projectService.setFileAddList(registFile, project, CoConstDef.CD_DTL_COMPONENT_ID_BOM,
                        depComponentCount, srcComponentCount, binComponentCount, isDepLoaded, isSrcLoaded, isBinLoaded);
            }

            // session cleanup per tab
            deleteSession(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.CD_DTL_COMPONENT_ID_DEP, prjId));
            deleteSession(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.SESSION_KEY_UPLOAD_REPORT_PROJECT_DEP, prjId));
            deleteSession(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.CD_DTL_COMPONENT_ID_SRC, prjId));
            deleteSession(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.SESSION_KEY_UPLOAD_REPORT_PROJECT_SRC, prjId));
            deleteSession(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.CD_DTL_COMPONENT_ID_BIN, prjId));
            deleteSession(CommonFunction.makeSessionKey(loginUserName(), CoConstDef.SESSION_KEY_UPLOAD_REPORT_PROJECT_BIN, prjId));

            // 7. SBOM save
            apiProjectService.registBom(prjId, CoConstDef.FLAG_YES, userInfo.getUserId());
            projectService.updateSecurityDataForProject(prjId);

            String uploadLogComment = "OSS Report Uploaded (by API)";

            CommentsHistory commentHisBean = new CommentsHistory();
            commentHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS);
            commentHisBean.setReferenceId(prjId);
            commentHisBean.setContents((comment == null ? "" : comment + "<br>") + uploadLogComment);
            commentHisBean.setLoginUserName(userInfo.getUserId());
            commentService.registComment(commentHisBean, false);


            try {
                History h = new History();
                h = projectService.work(project);
                h.sethAction(CoConstDef.ACTION_CODE_UPDATE);
                h.setLoginUserName(userInfo.getUserId());
                project = (Project) h.gethData();
                h.sethEtc(project.etcStr());
                historyService.storeData(h);
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }

            resultMap.put("success", true);
            resultMap.put("uploaded", uploadedList);
            resultMap.put("error", errorList);

        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @SuppressWarnings("unchecked")
    @ApiOperation(value = "Packaging 파일 업로드", notes = "프로젝트 Verification에 Packaging 파일을 추가합니다. 프로젝트당 최대 3개이며 verifyFlag가 Y이면 업로드 후 검증도 실행합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "업로드 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true}"))),
            @ApiResponse(code = 400, message = "파일 누락 또는 업로드 가능 개수 초과\n\n* Multipart 파일 파라미터 누락 메시지\n* `Up to 3 packaging files can be uploaded.`", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Up to 3 packaging files can be uploaded.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}")))
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_PACKAGE_UPLOAD})
    public ResponseEntity<Map<String, Object>> ossUploadPackage(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Package FIle", required = true) @RequestPart(required = true) MultipartFile packageFile,
            @ApiParam(value = "Verify when file is uploaded (YES : Y, NO : N)", allowableValues = "Y,N") @RequestParam(required = false, defaultValue = "N") String verifyFlag) {

        Map<String, Object> resultMap = new HashMap<String, Object>(); // 성공, 실패에 대한 정보를 return하기 위한 map;

        T2Users userInfo = userService.checkApiUserAuth(authorization); // token이 정상적인 값인지 확인
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_PACKAGE_UPLOAD, userInfo.getUserId(), prjId);
        if (!apiProjectService.checkUserAvailableToEditProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        String errorMsg = "";
        String afterFileSeq = "";
        boolean uploadFlag = false;

        Map<String, Object> check_result = apiProjectService.selectVerificationCheck(prjId);
        String useYn = (String) check_result.get("useYn");
        String packageFileSeq = (String) check_result.get("packageFileSeq").toString();

        if (CoConstDef.CD_OPEN_API_PACKAGE_FILE_LIMIT < Integer.parseInt(packageFileSeq)) {
            return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Up to 3 packaging files can be uploaded.");
        }

        String filePath = CommonFunction.emptyCheckProperty("packaging.path", "/upload/packaging") + "/" + prjId;
        UploadFile packageFileBean = apiFileService.uploadFile(packageFile, filePath); // packagingFile 등록
        afterFileSeq = packageFileBean.getRegistSeq();

        if (CoConstDef.FLAG_YES.equals(useYn) && CoConstDef.CD_OPEN_API_PACKAGE_FILE_LIMIT >= Integer.parseInt(packageFileSeq)) {
            // packaging File comment
            String uploadComment = "Packaging file, " + packageFileBean.getOriginalFilename() + ", was uploaded by " + userInfo.getUserId() + ". <br>";

            Map<String, Object> paramMap = new HashMap<String, Object>();
            paramMap = new HashMap<String, Object>();
            paramMap.put("prjId", prjId);
            paramMap.put("packageFileId", packageFileBean.getRegistSeq());
            paramMap.put("packageFileSeq", packageFileSeq);

            apiProjectService.updatePackageFile(paramMap);
            CommentsHistory commHisBean = new CommentsHistory();
            commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS);
            commHisBean.setReferenceId(prjId);
            commHisBean.setContents(uploadComment);
            commentService.registComment(commHisBean);

            errorMsg = null; // 정상적으로 처리됨.
            uploadFlag = true;
        } else {
            if (!CoConstDef.FLAG_YES.equals(useYn)) {
                errorMsg = String.format("Project not found. Project ID: %s", prjId); // 삭제된 project
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, errorMsg);
            }
        }

        try {
            String emailType = isEmpty(errorMsg) ? CoConstDef.CD_MAIL_PACKAGING_UPLOAD_SUCCESS : CoConstDef.CD_MAIL_PACKAGING_UPLOAD_FAILURE;

            CoMail mailBean = new CoMail(emailType);
            mailBean.setParamPrjId(prjId);
            mailBean.setParamExpansion1(packageFile.getOriginalFilename()); // packaging file name
            mailBean.setParamExpansion2(errorMsg);                            // error message
            mailBean.setToIds(new String[]{userInfo.getUserId()});
            mailBean.setLoginUserName(userInfo.getUserId());
            mailBean.setLoginUserRole(userInfo.getAuthority());

            CoMailManager.getInstance().sendMail(mailBean);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR);
        }

        // after upload complete, verify
        if ("Y".equals(verifyFlag) && uploadFlag) {
            try {
                Map<String, Object> file = new HashMap<>();

                List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
                Map<String, Object> map = new HashMap<String, Object>();
                Map<String, Object> resMap = null;

                List<String> fileSeqs = apiProjectService.getPackageFileList(prjId);

                map.put("prjId", prjId);
                map.put("fileSeqs", fileSeqs);

                String packagingComment = apiProjectService.setClearFiles(map);
                map.put("packagingComment", packagingComment);

                Map<String, Object> project = new HashMap<>();
                project.put("prjId", prjId);

                List<Map<String, Object>> list = apiProjectService.getVerifyOssList(project);
                list = apiProjectService.serMergeGridData(list);

                List<String> filePaths = new ArrayList<String>();
                List<String> componentsList = new ArrayList<String>();

                for (Map<String, Object> ossComponents : list) {
                    componentsList.add(Integer.toString((int) ossComponents.get("componentId")));
                    filePaths.add((String) ossComponents.get("filePath"));
                }

                map.put("gridFilePaths", filePaths);
                map.put("gridComponentIds", componentsList);

                boolean isChangedPackageFile = apiProjectService.getChangedPackageFile(prjId, fileSeqs);
                int seq = 1;

                map.put("packagingFileIdx", seq);
                map.put("isChangedPackageFile", isChangedPackageFile);

                for (String fileSeq : fileSeqs) {
                    map.put("fileSeq", fileSeq);
                    map.put("packagingFileIdx", seq++);
                    map.put("isChangedPackageFile", isChangedPackageFile);
                    result.add(apiProjectService.processVerification(map, file, project));
                }

                resMap = result.get(0);

                if (fileSeqs.size() > 1) {
                    resMap.put("verifyValid", result.get(result.size() - 1).get("verifyValid"));
                    resMap.put("fileCounts", result.get(result.size() - 1).get("fileCounts"));
                }

                apiProjectService.updateVerifyFileCount((ArrayList<String>) resMap.get("verifyValid"));
                apiProjectService.updateVerifyFileCount((HashMap<String, Object>) resMap.get("fileCounts"));
            } catch (Exception e) {
                log.error(e.getMessage(), e);
                return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        }

        resultMap.put("success", true);
        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @ApiOperation(value = "프로젝트 Editor 추가", notes = "프로젝트에 수정 권한을 가진 사용자를 한 명 이상 추가합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "추가 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true}"))),
            @ApiResponse(code = 400, message = "Editor ID 목록 누락", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Editor ID list is required.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}"))),
            @ApiResponse(code = 404, message = "추가할 사용자 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"User not found in FOSSLight Hub. User ID: user01\"}"))),
            
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_ADD_EDITOR})
    public ResponseEntity<Map<String, Object>> addPrjEditor(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project Id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Editor Id", required = true) @RequestParam(required = true) String[] idList) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_PROJECT_ADD_EDITOR, userInfo.getUserId(), prjId);
        Map<String, Object> resultMap = new HashMap<>();

        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        if (idList == null) {
            return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Editor ID list is required.");
        }

        for (String id : idList) {
            T2Users targetUser = new T2Users();
            targetUser.setUserId(id);
            T2Users existingUser = userService.getUser(targetUser);
            if (existingUser == null) {
                return responseService.errorResponse(HttpStatus.NOT_FOUND, "User not found in FOSSLight Hub. User ID: " + id);
            }
            Map<String, Object> param = new HashMap<>();
            param.put("prjId", prjId);
            param.put("division", existingUser.getDivision());
            param.put("userId", existingUser.getUserId());
            apiProjectService.insertWatcher(param);
        }
        resultMap.put("success", true);
        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @ApiOperation(value = "Security 담당자 지정", notes = "프로젝트의 Security responsible person을 사용자 ID로 지정합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "지정 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Security responsible person added successfully\",\"userId\":\"user01\",\"userName\":\"홍길동\"}"))),
            @ApiResponse(code = 400, message = "User ID 누락", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"User ID is required.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}"))),
            @ApiResponse(code = 404, message = "사용자 또는 프로젝트 없음\n\n* `User not found in FOSSLight Hub. User ID: {id}`\n* `Project not found. Project ID: {id}`", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"User not found in FOSSLight Hub. User ID: user01\"}")))
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_ADD_SECURITY_PERSON})
    public ResponseEntity<Map<String, Object>> addSecurityPerson(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project Id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "User ID", required = true) @RequestParam(required = true) String userId) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_PROJECT_ADD_SECURITY_PERSON, userInfo.getUserId(), prjId);
        Map<String, Object> resultMap = new HashMap<>();

        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        try {
            if (StringUtils.isEmpty(userId)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "User ID is required.");
            }

            // T2_Users 테이블에서 사용자 존재 여부 확인
            T2Users targetUser = new T2Users();
            targetUser.setUserId(userId);
            T2Users existingUser = userService.getUser(targetUser);

            if (existingUser == null) {
                return responseService.errorResponse(HttpStatus.NOT_FOUND, "User not found in FOSSLight Hub. User ID: " + userId);
            }

            // 기존 프로젝트 정보 조회
            Project project = projectService.getProjectBasicInfo(prjId);
            Project beforeProject = projectService.getProjectBasicInfo(prjId);
            Project afterProject = null;
            if (project == null) {
                return responseService.errorResponse(HttpStatus.NOT_FOUND, "Project not found. Project ID: " + prjId);
            }

            // Security responsible person 설정
            project.setSecPerson(userId);
            project.setSecPersonNm(existingUser.getUserName());

            // 프로젝트 업데이트
            projectService.updateSecurityPerson(project);

            afterProject = projectService.getProjectBasicInfo(prjId);
            String diffComment = CommonFunction.getDiffItemComment(beforeProject, afterProject, true);

            try {
                CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_CHANGED);
                mailBean.setParamPrjId(project.getPrjId());
                mailBean.setCompareDataBefore(beforeProject);
                mailBean.setCompareDataAfter(afterProject);
                mailBean.setLoginUserName(userInfo.getUserId());


                if (!isEmpty(diffComment)) {
                    CommentsHistory commHisBean = new CommentsHistory();
                    commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_HIS);
                    commHisBean.setReferenceId(project.getPrjId());
                    commHisBean.setContents(diffComment);
                    commHisBean.setStatus("Changed");
                    commentService.registComment(commHisBean);
                }
                CoMailManager.getInstance().sendMail(mailBean);

            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }

            resultMap.put("msg", "Security responsible person added successfully");
            resultMap.put("message", "Security responsible person added successfully");
            resultMap.put("userId", userId);
            resultMap.put("userName", existingUser.getUserName());

            return new ResponseEntity<>(resultMap, HttpStatus.OK);
        } catch (Exception e) {
            log.error("Error adding security responsible person: " + e.getMessage(), e);
            return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to add security responsible person: " + e.getMessage());
        }
    }

    @ApiOperation(value = "Security Mail 설정", notes = "프로젝트 Security Mail 사용 여부를 설정합니다. N인 경우 secMailDesc가 필수입니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "설정 성공 (주의: secMailYn 값 및 상태에 따라 secMailDesc 반환 형태가 달라질 수 있습니다)\n* `secMailYN:N` 인 경우, secMailDesc가 프로젝트에 설정된 값으로 리턴됩니다", response = Map.class,
                    examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Security enable setting updated successfully\",\"secMailYn\":\"Y\",\"secMailDesc\":\"Enable\"}"))),
            @ApiResponse(code = 400, message = "Security Mail 파라미터 오류\n\n* `Security Enable (secMailYn) is required.`\n* `Security Enable (secMailYn) must be Y or N.`\n* `Security Description (secMailDesc) is required when Security Enable is N.`", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Security Enable (secMailYn) must be Y or N.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}"))),
            @ApiResponse(code = 404, message = "프로젝트 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Project not found. Project ID: 123\"}")))
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_SET_SECURITY_MAIL})
    public ResponseEntity<Map<String, Object>> setSecurityMail(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project Id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Security Enable (Y: Enable, N: Disable)", required = true, allowableValues = "Y,N") @RequestParam(required = true) String secMailYn,
            @ApiParam(value = "Security Description (Required when secMailYn is N)", required = false) @RequestParam(required = false) String secMailDesc) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_PROJECT_SET_SECURITY_MAIL, userInfo.getUserId(), prjId);
        Map<String, Object> resultMap = new HashMap<>();

        userService.changeSession(userInfo.getUserId());

        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", prjId));
        }

        try {
            if (StringUtils.isEmpty(secMailYn)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Security Enable (secMailYn) is required.");
            }

            if (!secMailYn.equals("Y") && !secMailYn.equals("N")) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Security Enable (secMailYn) must be Y or N.");
            }

            // Security Enable이 N인 경우 설명이 필수
            if (secMailYn.equals("N") && StringUtils.isEmpty(secMailDesc)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Security Description (secMailDesc) is required when Security Enable is N.");
            }

            // 기존 프로젝트 정보 조회
            Project project = projectService.getProjectBasicInfo(prjId);
            Project beforeProject = projectService.getProjectBasicInfo(prjId);
            Project afterProject = null;
            if (project == null) {
                return responseService.errorResponse(HttpStatus.NOT_FOUND, "Project not found. Project ID: " + prjId);
            }

            // Security enable 설정
            Project param = new Project();
            param.setPrjId(prjId);
            param.setSecMailYn(secMailYn);
            if (secMailYn.equals("N")) {
                param.setSecMailDesc(secMailDesc);
            } else {
                param.setSecMailDesc("Enable");
            }

            // 프로젝트 업데이트
            projectService.updateProjectMaster(param);

            afterProject = projectService.getProjectBasicInfo(prjId);
            String diffComment = CommonFunction.getDiffItemComment(beforeProject, afterProject, true);

            try {
                CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_CHANGED);
                mailBean.setParamPrjId(project.getPrjId());
                mailBean.setCompareDataBefore(beforeProject);
                mailBean.setCompareDataAfter(afterProject);
                mailBean.setLoginUserName(userInfo.getUserId());

                if (!isEmpty(diffComment)) {
                    CommentsHistory commHisBean = new CommentsHistory();
                    commHisBean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_HIS);
                    commHisBean.setReferenceId(project.getPrjId());
                    commHisBean.setContents(diffComment);
                    commHisBean.setStatus("Changed");
                    commentService.registComment(commHisBean);
                }
                CoMailManager.getInstance().sendMail(mailBean);

            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }

            resultMap.put("msg", "Security enable setting updated successfully.");
            resultMap.put("message", "Security enable setting updated successfully.");
            resultMap.put("secMailYn", secMailYn);
            resultMap.put("secMailDesc", project.getSecMailDesc());

            return new ResponseEntity<>(resultMap, HttpStatus.OK);
        } catch (Exception e) {
            log.error("Error setting security enable: " + e.getMessage(), e);
            return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to set security enable: " + e.getMessage());
        }
    }

    @ApiOperation(
            value = "프로젝트 Security JSON 조회",
            notes = "조회 권한이 있는 프로젝트의 Security 탭 데이터를 JSON으로 반환합니다." +
                    "\n\n* `tabName` 파라미터는 Security 탭의 필터를 지정합니다. 기본값은 `all`이며, `fullDiscovered` 또는 `needToResolve`를 선택할 수 있습니다." +
                    "\n     * `fullDiscovered`: 모든 발견된 보안 이슈를 포함합니다." +
                    "\n     * `needToResolve`: 해결이 필요한 보안 이슈만 포함합니다.")
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "조회 성공" +
                    "\n\n* `securityStatus`: SAFE, MODERATED, VULNERABLE 중 하나의 상태를 가짐." +
                    "\n     * `SAFE`: 조치할 항목이 없는 상태" +
                    "\n     * `MODERATED`: 발견된 취약점은 있으나 즉시 조치 필요한 취약점은 없는 상태" +
                    "\n     * `VULNERABLE`: 치명/주요 취약점 또는 악용 가능한 보안 결함이 확인되어 우선 조치가 필요한 상태",
                    response = Map.class,
                    examples = @Example(@ExampleProperty(mediaType = "application/json",
                            value = ProjectApiExampleConstants.PROJECT_SECURITY_JSON_SUCCESS_EXAMPLE))),
            @ApiResponse(code = 404, message = "프로젝트가 없거나 조회 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Project 123 not exist or User doesn't have permission for the project\"}")))
    })
    @GetMapping(value = {Url.APIV2.FOSSLIGHT_API_PROJECT_SECURITY_EXPORT_JSON})
    public ResponseEntity<Map<String, Object>> getPrjSecurityExportJson(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId,
            @ApiParam(value = "Security filter tab", allowableValues = "all,fullDiscovered,needToResolve")
            @ValuesAllowed(propName = "tabName", values = {"all", "fullDiscovered", "needToResolve"})
            @RequestParam(required = false, defaultValue = "all") String tabName) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceId={} contextTab={}",
                Url.APIV2.FOSSLIGHT_API_PROJECT_SECURITY_EXPORT_JSON, userInfo.getUserId(), prjId, tabName);
        Map<String, Object> resultMap = new HashMap<String, Object>();

        List<String> prjIdList = new ArrayList<String>();
        prjIdList.add(prjId);

        Map<String, Object> paramMap = new HashMap<String, Object>();
        paramMap.put("userId", userInfo.getUserId());
        paramMap.put("userRole", userRole(userInfo));
        paramMap.put("prjId", prjIdList);
        paramMap.put("distributionType", "normal");

        boolean searchFlag = apiProjectService.existProjectCnt(paramMap);

        if (!searchFlag) {
            return responseService.errorResponse(HttpStatus.NOT_FOUND,
                    String.format("Project %s not exist or User doesn't have permission for the project", prjId));
        }

        resultMap = apiProjectService.getPrjSecurityExportJson(prjId, tabName);

        return ResponseEntity.ok(resultMap);
    }

    @ApiOperation(value = "프로젝트 Security Report 파일 다운로드", notes = "프로젝트 Security Report를 생성하여 파일로 다운로드합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "파일 다운로드 성공", response = FileSystemResource.class),
            @ApiResponse(code = 404, message = "프로젝트가 없거나 조회 권한 없음, 또는 파일 정보 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"File information not found.\"}")))
    })
    @GetMapping(value = {"${api.v2.project.security.export-file.path:/projects/{id}/security/file}"})
    public ResponseEntity<?> getPrjSecurityDownload(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Project id", required = true) @PathVariable(name = "id") String prjId) throws Exception {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                Url.APIV2.FOSSLIGHT_API_PROJECT_SECURITY_EXPORT_FILE, userInfo.getUserId(), prjId);

        List<String> prjIdList = new ArrayList<String>();
        prjIdList.add(prjId);

        Map<String, Object> paramMap = new HashMap<String, Object>();
        paramMap.put("userId", userInfo.getUserId());
        paramMap.put("userRole", userRole(userInfo));
        paramMap.put("prjId", prjIdList);
        paramMap.put("distributionType", "normal");

        if (!apiProjectService.existProjectCnt(paramMap)) {
            return responseService.errorResponse(HttpStatus.NOT_FOUND,
                    String.format("Project %s not exist or User doesn't have permission for the project", prjId));
        }

        String securityParam = String.format("{\"prjId\":\"%s\",\"code\":\"security\"}", prjId);
        String downloadId = ExcelDownLoadUtil.getExcelDownloadId("security", securityParam, RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX);
        if (isEmpty(downloadId)) {
            return responseService.errorResponse(HttpStatus.NOT_FOUND, FILE_INFORMATION_NOT_FOUND_MESSAGE);
        }

        T2File fileInfo = fileService.selectFileInfo(downloadId);
        if (fileInfo == null) {
            return responseService.errorResponse(HttpStatus.NOT_FOUND, FILE_INFORMATION_NOT_FOUND_MESSAGE);
        }

        String filePath = fileInfo.getLogiPath();
        if (!filePath.endsWith("/")) {
            filePath += "/";
        }

        return excelToResponseEntity(filePath + fileInfo.getLogiNm(), fileInfo.getOrigNm());
    }

    @ApiOperation(value = "프로젝트 Notice 다운로드", notes = "발행된 프로젝트 Notice HTML 파일을 다운로드합니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "파일 다운로드 성공", response = FileSystemResource.class),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}"))),
            @ApiResponse(code = 404, message = "발행된 Notice 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Notice has not been published for given project.\"}"))),

    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_PROJECT_GET_NOTICE})
    public ResponseEntity getProjectNotice(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "project ID", required = false) @PathVariable(required = true, name = "id") String prjId,
            HttpServletRequest req
    ) throws Exception {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                APIV2.FOSSLIGHT_API_PROJECT_GET_NOTICE, userInfo.getUserId(), prjId);
        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(prjId);
        }

        OssNotice ossNotice = verificationService.selectOssNoticeOne(prjId);

        if (ossNotice == null) {
            return responseService.errorResponse(HttpStatus.NOT_FOUND, "Notice has not been published for given project.");
        }

        var downloadId = verificationService.getNoticeHtmlFileForPreview(ossNotice);

        T2File fileInfo = fileService.selectFileInfo(downloadId);
        String filePath = fileInfo.getLogiPath();

        if (!filePath.endsWith("/")) {
            filePath += "/";
        }

        filePath += fileInfo.getLogiNm();

        return excelToResponseEntity(filePath, fileInfo.getOrigNm());
    }


    @ApiOperation(value = "다른 프로젝트 OSS 불러오기", notes = "프로젝트 ID 또는 이름으로 원본 프로젝트를 찾아 대상 프로젝트의 dep, src 또는 bin 탭으로 OSS 컴포넌트를 불러옵니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "불러오기 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true}"))),
            @ApiResponse(code = 400, message = "ID·검색조건·탭 오류 또는 불러올 데이터 없음\n\n* `targetPrjId is not in the correct format`\n* `the prjIdToLoad is missing`\n* `prjIdToLoad is not in the correct format`\n* `Please enter other prjIdToLoad that is different from targetPrjId`\n* `the prjNameToLoad is missing`\n* 서비스에서 반환한 상세 오류 메시지", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"the prjIdToLoad is missing\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123. Check Permission or Project Status\"}"))),
            
    })
    @PostMapping(value = {Url.APIV2.FOSSLIGHT_API_OSS_LOAD})
    public ResponseEntity<Map<String, Object>> ossLoad(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Target Project ID", required = true) @PathVariable(name = "id") String targetPrjId,
            @ApiParam(value = "Load Target Tab Name (Valid Input: dep, src, bin)", required = true, allowableValues = "dep, src, bin")
            @ValuesAllowed(propName = "tabName", values = {"dep", "src", "bin"}) @PathVariable(name = "tab_name") String tabName,
            @ApiParam(value = "Search Condition (Project ID : id, Project Name : name)", required = true, allowableValues = "id,name")
            @ValuesAllowed(propName = "searchCondition", values = {"id", "name"}) @RequestParam(required = true) String searchCondition,
            @ApiParam(value = "Project ID to Load") @RequestParam(required = false) String prjIdToLoad,
            @ApiParam(value = "Project Name to Load") @RequestParam(required = false) String prjNameToLoad,
            @ApiParam(value = "Project Version to Load") @RequestParam(required = false) String prjVersionToLoad,
            @ApiParam(value = "Reset Flag (YES : Y, NO : N)", allowableValues = "Y, N")
            @ValuesAllowed(propName = "resetFlag", values = {"Y", "N"}) @RequestParam(required = false, defaultValue = "Y") String resetFlag) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                Url.APIV2.FOSSLIGHT_API_OSS_LOAD, userInfo.getUserId(), targetPrjId);
        Map<String, Object> resultMap = new HashMap<String, Object>();

        String errorMsgCode = CoConstDef.CD_OPEN_API_PARAMETER_ERROR_MESSAGE;

        if (!apiProjectService.checkUserAvailableToEditProject(userInfo, targetPrjId)) {
            throw new CProjectNotAvailableException(String.format("%s. Check Permission or Project Status", targetPrjId));
        }

        Map<String, Object> paramMap = new HashMap<>();

            // Parameter validation check:
            if (!StringUtils.isEmpty(targetPrjId) && !targetPrjId.chars().allMatch(Character::isDigit)) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, "targetPrjId is not in the correct format");
            }

            paramMap.put("targetPrjId", targetPrjId);
            paramMap.put("resetFlag", CoConstDef.FLAG_YES.equals(StringUtils.isEmpty(resetFlag) ? "Y" : resetFlag));

            switch (searchCondition) {
                case "id":
                    // Check if project ID is entered
                    if (StringUtils.isEmpty(prjIdToLoad)) {
                        return responseService.errorResponse(HttpStatus.BAD_REQUEST, "the prjIdToLoad is missing");
                    }

                    if (!StringUtils.isEmpty(prjIdToLoad) && !prjIdToLoad.chars().allMatch(Character::isDigit)) {
                        return responseService.errorResponse(HttpStatus.BAD_REQUEST, "prjIdToLoad is not in the correct format");
                    }

                    // Check for duplication of targetPrjId with prjIdToLoad
                    if (targetPrjId.equals(prjIdToLoad)) {
                        return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Please enter other prjIdToLoad that is different from targetPrjId");
                    }
                    paramMap.put("prjIdToLoad", prjIdToLoad);
                    break;

                case "name":
                    // Check if project name is entered
                    if (StringUtils.isEmpty(prjNameToLoad)) {
                        return responseService.errorResponse(HttpStatus.BAD_REQUEST, "the prjNameToLoad is missing");
                    }

                    paramMap.put("prjNameToLoad", prjNameToLoad);
                    paramMap.put("prjVersionToLoad", prjVersionToLoad);
                    break;

                default:
                    break;
            }

            switch (tabName) {
                case "dep":
                    resultMap = apiProjectService.registProjectOssComponent(paramMap, CoConstDef.CD_DTL_COMPONENT_ID_DEP);
                    break;
                case "src":
                    resultMap = apiProjectService.registProjectOssComponent(paramMap, CoConstDef.CD_DTL_COMPONENT_ID_SRC);
                    break;
                case "bin":
                    resultMap = apiProjectService.registProjectOssComponent(paramMap, CoConstDef.CD_DTL_COMPONENT_ID_BIN);
                    break;
            }

            // Check if resultMap contains a "msg" key and return failure result if it does
            if (errorMsgCode.equals(resultMap.get("code"))) {
                return responseService.errorResponse(HttpStatus.BAD_REQUEST, (String) resultMap.get("msg"));
            }

        resultMap.put("success", true);
        return new ResponseEntity<>(resultMap, HttpStatus.OK);
    }

    @ApiOperation(value = "프로젝트 삭제", notes = "프로젝트 생성자, Editor 또는 관리자가 프로젝트를 삭제합니다. 일반 사용자는 배포 중이거나 배포 완료된 프로젝트를 삭제할 수 없습니다.")
    @ApiResponses({
            @ApiResponse(code = 200, message = "삭제 성공", response = Map.class, examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"success\":true,\"message\":\"123 is deleted\"}"))),
            @ApiResponse(code = 400, message = "삭제 권한 없음 또는 배포 프로젝트\n\n* `Cannot delete project.`\n* `Cannot delete distributed project.`", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"Cannot delete distributed project.\"}"))),
            @ApiResponse(code = 403, message = "프로젝트 수정 권한 없음", examples = @Example(@ExampleProperty(mediaType = "application/json", value = "{\"message\":\"The user does not have edit permissions for Project 123\"}")))
    })
    @DeleteMapping(value = {Url.APIV2.FOSSLIGHT_API_PROJECT_BY_ID})
    public ResponseEntity<Map<String, Object>> deleteProject(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "Target Project ID", required = true) @PathVariable(name = "id") String prjId
    ) {
        Map<String, Object> resultMap = new HashMap<String, Object>();

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=DELETE api=/api/v2{} actor={} resourceType=PROJECT resourceId={}",
                Url.APIV2.FOSSLIGHT_API_PROJECT_BY_ID, userInfo.getUserId(), prjId);
        if (!apiProjectService.checkUserHasProject(userInfo, prjId)) {
            throw new CProjectNotAvailableException(prjId);
        }

        Project project = new Project();
        project.setPrjId(prjId);
        Project projectInfo = projectService.getProjectDetail(project);

        boolean hasPermission = false;
        List<String> permissionCheckUserList = new ArrayList<>();
        if (!isEmpty(projectInfo.getCreator())) {
            permissionCheckUserList.add(projectInfo.getCreator());
        }
        if (CollectionUtils.isNotEmpty(projectInfo.getWatcherList())) {
            for (Project watcher : projectInfo.getWatcherList()) {
                if (!permissionCheckUserList.contains(watcher.getPrjUserId())) {
                    permissionCheckUserList.add(watcher.getPrjUserId());
                }
            }
        }
        if (CollectionUtils.isNotEmpty(permissionCheckUserList)) {
            for (String checkUserId : permissionCheckUserList) {
                if (checkUserId.equalsIgnoreCase(userInfo.getUserId())) {
                    hasPermission = true;
                    break;
                }
            }
        }

        if (!userInfo.getAuthority().equalsIgnoreCase("ROLE_ADMIN") && !hasPermission) {
            return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Cannot delete project.");
        } else if (!userInfo.getAuthority().equalsIgnoreCase("ROLE_ADMIN") && hasPermission
                && (Objects.equals(projectInfo.getDistributionStatus(), CoConstDef.CD_DTL_DISTRIBUTE_STATUS_DEPLOIDED) || Objects.equals(projectInfo.getDistributionStatus(), CoConstDef.CD_DTL_DISTRIBUTE_STATUS_PROCESS))) {
            return responseService.errorResponse(HttpStatus.BAD_REQUEST, "Cannot delete distributed project.");
        }

        try {
            History h = new History();
            h = projectService.work(project);
            h.sethAction(CoConstDef.ACTION_CODE_DELETE);
            h.setModifier(userInfo.getUserId());
            historyService.storeData(h);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }

        try {
            CoMail mailBean = new CoMail(CoConstDef.CD_MAIL_TYPE_PROJECT_DELETED);
            mailBean.setLoginUserName(userInfo.getUserId());
            mailBean.setLoginUserRole(userInfo.getAuthority());
            mailBean.setParamPrjId(project.getPrjId());
            mailBean.setParamPrjInfo(projectInfo);

            if (!isEmpty(project.getUserComment())) {
                mailBean.setComment(project.getUserComment());
            }

            CoMailManager.getInstance().sendMail(mailBean);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }

        try {
            projectService.deleteProject(project);

            try {
                // Delete project ref files
                projectService.deleteProjectRefFiles(projectInfo);
                resultMap.put("success", true);
                resultMap.put("msg", prjId + " is deleted.");
                resultMap.put("message", prjId + " is deleted.");
                return new ResponseEntity<>(resultMap, HttpStatus.OK);
            } catch (Exception e) {
                log.error(e.getMessage());
                resultMap.put("msg", "Error occurs during remove ref files. Please report this issue");
                resultMap.put("message", "Error occurs during remove ref files. Please report this issue");
                return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            resultMap.put("msg", "Error occurs during remove ref files. Please report this issue");
            resultMap.put("message", "Error occurs during remove ref files. Please report this issue");
            return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private boolean hasAnyProjectUpdateParam(String prjName, String prjVersion, String additionalInformation,
                                             String distributionType, String osType, String osTypeEtc,
                                             String distributionSite, String networkServerType, String noticeType,
                                             String noticeTypeEtc, String priority) {
        return prjName != null || prjVersion != null || additionalInformation != null || distributionType != null
                || osType != null || osTypeEtc != null || distributionSite != null || networkServerType != null
                || noticeType != null || noticeTypeEtc != null || priority != null;
    }

    private boolean hasRestrictedUpdateParamForCompleteProject(String prjName, String distributionType,
                                                               String osType, String osTypeEtc, String distributionSite,
                                                               String networkServerType, String noticeType, String noticeTypeEtc,
                                                               String priority) {
        return prjName != null || distributionType != null || osType != null || osTypeEtc != null
                || distributionSite != null || networkServerType != null || noticeType != null
                || noticeTypeEtc != null || priority != null;
    }

    private String makeApiProjectUpdateComment(Map<String, Object> beforeMap, Map<String, Object> afterMap, String userComment) {
        StringBuilder comment = new StringBuilder();

        if (!isEmpty(userComment)) {
            comment.append("<p>").append(HtmlUtils.htmlEscape(Objects.toString(userComment, ""))).append("</p>");
        }

        comment.append("<p>project information updated (by API)</p>");

        for (Map.Entry<String, Object> beforeEntry : beforeMap.entrySet()) {
            String key = beforeEntry.getKey();
            Object afterValue = afterMap.get(key);
            String beforeDisplayValue = getProjectUpdateFieldDisplayValue(key, beforeEntry.getValue());
            String afterDisplayValue = getProjectUpdateFieldDisplayValue(key, afterValue);
            comment.append("<p><strong>").append(getProjectUpdateFieldDisplayName(key)).append("</strong><br />");
            comment.append("Before : ").append(HtmlUtils.htmlEscape(beforeDisplayValue)).append("<br />");
            comment.append("After : <span style='background-color:yellow'>")
                    .append(HtmlUtils.htmlEscape(afterDisplayValue)).append("</span></p>");
        }

        return comment.toString();
    }

    private String getProjectUpdateFieldDisplayName(String key) {
        switch (key) {
            case "prjName":
                return "Project Name";
            case "prjVersion":
                return "Project Version";
            case "additionalInformation":
                return "Additional Information";
            case "distributionType":
                return "Type";
            case "osType":
                return "OS Type";
            case "osTypeEtc":
                return "OS Type etc";
            case "distributionSite":
                return "Distribution Site";
            case "networkServerType":
                return "Network Service";
            case "noticeType":
                return "OSS Notice";
            case "noticeTypeEtc":
                return "Notice Platform";
            case "priority":
                return "Priority";
            default:
                return key;
        }
    }

    private String getProjectUpdateFieldDisplayValue(String key, Object value) {
        String valueAsString = Objects.toString(value, "");
        if (isEmpty(valueAsString)) {
            return "";
        }

        switch (key) {
            case "distributionType":
                return getCodeNameOrRawValue(CoConstDef.CD_DISTRIBUTION_TYPE, valueAsString);
            case "osType":
                return getCodeNameOrRawValue(CoConstDef.CD_OS_TYPE, valueAsString);
            case "distributionSite":
                return getCodeNameOrRawValue(CoConstDef.CD_DISTRIBUTE_CODE, valueAsString);
            case "networkServerType":
                return getCodeNameOrRawValue(CoConstDef.CD_NETWORK_SERVER, valueAsString);
            case "noticeType":
                return getCodeNameOrRawValue(CoConstDef.CD_NOTICE_TYPE, valueAsString);
            case "noticeTypeEtc":
                return getCodeNameOrRawValue(CoConstDef.CD_PLATFORM_GENERATED, valueAsString);
            case "priority":
                return getCodeNameOrRawValue(CoConstDef.CD_PROJECT_PRIORITY, valueAsString);
            default:
                return valueAsString;
        }
    }

    private String getCodeNameOrRawValue(String codeNo, String codeDetailNo) {
        String codeName = CoCodeManager.getCodeString(codeNo, codeDetailNo);
        return isEmpty(codeName) ? codeDetailNo : codeName;
    }

    private void addChangedField(Map<String, Object> beforeMap, Map<String, Object> afterMap, String key, Object beforeValue, Object afterValue) {
        String beforeString = beforeValue == null ? "" : beforeValue.toString();
        String afterString = afterValue == null ? "" : afterValue.toString();

        if (!Objects.equals(beforeString, afterString)) {
            beforeMap.put(key, beforeString);
            afterMap.put(key, afterString);
        }
    }
}
