/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package oss.fosslight.api.controller.v2;

import io.swagger.annotations.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import oss.fosslight.CoTopComponent;
import oss.fosslight.api.annotation.ApiCommonResponses;
import oss.fosslight.api.annotation.InternalApi;
import oss.fosslight.api.doc.example.OssApiExampleConstants;
import oss.fosslight.api.dto.ListLicenseDto;
import oss.fosslight.api.dto.ListOssDto;
import oss.fosslight.api.dto.ListOssSearchDto;
import oss.fosslight.api.service.RestResponseService;
import oss.fosslight.common.CoCodeManager;
import oss.fosslight.common.CoConstDef;
import oss.fosslight.common.Url;
import oss.fosslight.common.Url.APIV2;
import oss.fosslight.domain.OssMaster;
import oss.fosslight.domain.T2Users;
import oss.fosslight.service.ApiLicenseService;
import oss.fosslight.service.ApiOssService;
import oss.fosslight.service.OssService;
import oss.fosslight.service.RefineOssService;
import oss.fosslight.service.T2UserService;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Api(tags = {"01. OSS & License"}, description = " ")
@RequiredArgsConstructor
@ApiCommonResponses
@RestController
@RequestMapping(value = "/api/v2")
@Validated
public class ApiOssV2Controller extends CoTopComponent {
    private final RestResponseService responseService;

    private final T2UserService userService;

    private final ApiOssService apiOssService;

    private final OssService ossService;

    private final ApiLicenseService apiLicenseService;
    
    private final RefineOssService refineOssService;

    protected static final Logger log = LoggerFactory.getLogger("DEFAULT_LOG");
    protected static final Logger auditLog = LoggerFactory.getLogger("apiaudit");


    @ApiOperation(value = "OSS 목록 조회", notes = "OSS 이름, 버전, Download URL, CVE ID 또는 OSS Version ID로 OSS를 검색합니다.")
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "성공",
                    response = ListOssDto.Result.class,
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json",
                            value = OssApiExampleConstants.OSS_LIST_SEARCH_SUCCESS_EXAMPLE))
            ),
            @ApiResponse(
                    code = 400,
                    message = "잘못된 요청 - countPerPage/page 검증 실패\n\n",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"message\": \"Input value=0. countPerPage must be larger than 1\"}"))
            )
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_OSS_SEARCH})
    public @ResponseBody ResponseEntity<ListOssDto.Result> getOssInfo(
            @ApiParam(hidden=true) @RequestHeader String authorization,
            @ApiParam(value = "OSS Name", required = false) @RequestParam(required = false) String ossName,
            @ApiParam(value = "OSS Name Exact Flag (values: Y or N)") @RequestParam(required = false, defaultValue="Y") String ossNameExact,
            @ApiParam(value = "OSS Version", required = false) @RequestParam(required = false) String ossVersion,
            @ApiParam(value = "Download Location", required = false) @RequestParam(required = false) String downloadLocation,
            @ApiParam(value = "Download Location Exact Flag (values: Y or N)", required = false) @RequestParam(required = false, defaultValue="Y") String downloadLocationExact,
            @ApiParam(value = "CVE ID", required = false) @RequestParam(required = false) String cveId,
            @ApiParam(value = "OSS Version ID", required = false) @RequestParam(required = false) String ossId,
            @ApiParam(value = "Count Per Page (max: 10000)", required = false)
            @Min(value = 1, message="Input value=${validatedValue}. countPerPage must be larger than {value}") @RequestParam(required = false, defaultValue="10000") int countPerPage,
            @ApiParam(value = "Page", required = false)
            @Min(value=1, message="Input value=${validatedValue}. page must be larger than {value}") @RequestParam(required = false, defaultValue="1") int page
    ) {
        // 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={}",
                APIV2.FOSSLIGHT_API_OSS_SEARCH, userInfo.getUserId());

        ListOssDto.Request ossQuery =
                ListOssDto.Request.builder()
                        .ossName(ossName)
                        .url(downloadLocation)
                        .ossVersion(ossVersion)
                        .ossNameExact(Objects.equals(ossNameExact, "Y"))
                        .urlExact(Objects.equals(downloadLocationExact, "Y"))
                        .cveId(cveId != null ? cveId.trim() : null)
                        .ossId(ossId != null ? ossId.trim() : null)
                        .build();
        ossQuery.setPage(page);
        ossQuery.setCountPerPage(countPerPage);

        var map = apiOssService.listV2Oss(ossQuery);
        if (!userService.isApiAdmin(authorization) && map.list != null) {
            map.list.forEach(oss -> oss.setExclude(null));
        }
        return ResponseEntity.ok(map);
    }

    @InternalApi
    @ApiOperation(value = "OSS 조회", notes = "OSS Name, OSS Version, OSS Common ID, OSS Version ID로 OSS를 검색합니다. ossNameExact 기본값은 true이며 완전 일치로 검색합니다. ossVersion, ossCommonId, ossVersionId는 완전 일치로만 검색합니다. ossCommonId와 ossVersionId는 여러 값을 입력할 수 있습니다. 결과는 OSS Common ID별로 그룹핑하며, OSS Common 정보는 versions에 반복하지 않습니다. page와 countPerPage는 OSS Common ID 기준으로 적용합니다.")
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "성공",
                    response = ListOssSearchDto.Result.class,
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json",
                            value = OssApiExampleConstants.OSS_GROUPED_SEARCH_SUCCESS_EXAMPLE))
            ),
            @ApiResponse(
                    code = 400,
                    message = "잘못된 요청 - countPerPage/page 검증 실패\n\n",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"message\": \"Input value=0. countPerPage must be larger than 1\"}"))
            )
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_OSS_GROUPED_SEARCH})
    public ResponseEntity<ListOssSearchDto.Result> searchOss(
            @ApiParam(hidden = true) @RequestHeader String authorization,
            @ApiParam(value = "OSS Name") @RequestParam(required = false) String ossName,
            @ApiParam(value = "OSS Name Exact Match (true: exact, false: partial)", defaultValue = "true")
            @RequestParam(required = false, defaultValue = "true") boolean ossNameExact,
            @ApiParam(value = "OSS Version (exact match)") @RequestParam(required = false) String ossVersion,
            @ApiParam(value = "OSS Common ID (exact match, multiple values allowed)") @RequestParam(required = false) String[] ossCommonId,
            @ApiParam(value = "OSS Version ID (exact match, multiple values allowed)") @RequestParam(required = false) String[] ossVersionId,
            @ApiParam(value = "Count Per Page (max: 1000)", required = false)
            @Min(value = 1, message = "Input value=${validatedValue}. countPerPage must be larger than {value}")
            @Max(value = 1000, message = "Input value=${validatedValue}. countPerPage must be smaller than or equal to {value}")
            @RequestParam(required = false, defaultValue = "100") int countPerPage,
            @ApiParam(value = "Page", required = false)
            @Min(value = 1, message = "Input value=${validatedValue}. page must be larger than {value}")
            @RequestParam(required = false, defaultValue = "1") int page) {
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={}",
                APIV2.FOSSLIGHT_API_OSS_GROUPED_SEARCH, userInfo.getUserId());

        ListOssDto.Request ossQuery = ListOssDto.Request.builder()
                .ossName(ossName)
                .ossVersion(ossVersion)
                .ossNameExact(ossNameExact)
                .ossCommonIds(splitValues(ossCommonId))
                .ossIds(splitValues(ossVersionId))
                .build();
        ossQuery.setPage(page);
        ossQuery.setCountPerPage(countPerPage);
        return ResponseEntity.ok(apiOssService.searchV2Oss(ossQuery));
    }

    private static List<String> splitValues(String[] values) {
        List<String> result = new ArrayList<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            if (value == null) {
                continue;
            }
            Arrays.stream(value.split(","))
                    .map(String::trim)
                    .filter(item -> !item.isEmpty())
                    .forEach(result::add);
        }
        return result;
    }


    @ApiOperation(value = "License 목록 조회", notes = "License 이름으로 License 정보를 검색합니다. 이름의 완전 일치 여부와 페이지 정보를 지정할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "성공",
                    response = ListLicenseDto.Result.class,
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json",
                            value = OssApiExampleConstants.LICENSE_LIST_SEARCH_SUCCESS_EXAMPLE))
            ),
            @ApiResponse(
                    code = 400,
                    message = "잘못된 요청 - countPerPage/page 검증 실패\n\n",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"message\": \"Input value=0. countPerPage must be larger than 1\"}"))
            )
    })
    @GetMapping(value = {APIV2.FOSSLIGHT_API_LICENSE_SEARCH})
    public @ResponseBody ResponseEntity<ListLicenseDto.Result> getLicenseInfo(
            @ApiParam(hidden=true) @RequestHeader String authorization,
            @ApiParam(value = "License Name", required = false) @RequestParam(required = false) String licenseName,
            @ApiParam(value = "License Name Exact Flag (values: Y or N)", required = false) @RequestParam(required = false, defaultValue="Y") String licenseNameExact,
            @ApiParam(value = "Count Per Page (max 10000)", required = false)
            @Min(value = 1, message="Input value=${validatedValue}. countPerPage must be larger than {value}") @RequestParam(required = false, defaultValue="10000") int countPerPage,
            @ApiParam(value = "Page", required = false)
            @Min(value=1, message="Input value=${validatedValue}. page must be larger than {value}") @RequestParam(required = false, defaultValue="1") int page) {

        // 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={}",
                APIV2.FOSSLIGHT_API_LICENSE_SEARCH, userInfo.getUserId());
        Map<String, Object> resultMap = new HashMap<String, Object>();

        ListLicenseDto.Request licenseQuery =
                ListLicenseDto.Request.builder()
                        .licenseName(licenseName)
                        .licenseNameExact(Objects.equals(licenseNameExact, "Y"))
                        .build();
        licenseQuery.setPage(page);
        licenseQuery.setCountPerPage(countPerPage);

        var map = apiLicenseService.listLicenses(licenseQuery);
        return ResponseEntity.ok(map);
    }

//
//    @ApiOperation(value = "Search OSS List", notes = "OSS 조회")
//    @ApiImplicitParams({
//            @ApiImplicitParam(name = "Authorization", value = "token", required = true, dataType = "String", paramType = "header")
//    })
//    @GetMapping(value = {APIV2.FOSSLIGHT_API_OSS_SEARCH})
//    public ResponseEntity<Map<String, Object>> getOssInfo(
//            @RequestHeader String authorization,
//            @ApiParam(value = "OSS Name", required = true) @RequestParam(required = true) String ossName,
//            @ApiParam(value = "OSS Version", required = false) @RequestParam(required = false) String ossVersion,
//            @ApiParam(value = "Download Location", required = false) @RequestParam(required = false) String downloadLocation
//    ) {
//
//        // 사용자 인증
//        userService.checkApiUserAuth(authorization);
//        Map<String, Object> resultMap = new HashMap<String, Object>();
//        Map<String, Object> paramMap = new HashMap<String, Object>();
//
//        try {
//            paramMap.put("ossName", ossName);
//            paramMap.put("ossVersion", ossVersion);
//            paramMap.put("downloadLocation", downloadLocation);
//            List<Map<String, Object>> content = apiOssService.getOssInfo(paramMap);
//
//            if (content.size() > 0) {
//                resultMap.put("content", content);
//            }
//
//            return ResponseEntity.ok(resultMap);
//        } catch (Exception e) {
//            return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR,
//                    CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, CoConstDef.CD_OPEN_API_UNKNOWN_ERROR_MESSAGE));
//        }
//    }
//
//    @ApiOperation(value = "Search License Info", notes = "License Info 조회")
//    @ApiImplicitParams({
//            @ApiImplicitParam(name = "Authorization", value = "token", required = true, dataType = "String", paramType = "header")
//    })
//    @GetMapping(value = {APIV2.FOSSLIGHT_API_LICENSE_SEARCH})
//    public ResponseEntity<Map<String, Object>> getLicenseInfo(
//            @RequestHeader String authorization,
//            @ApiParam(value = "License Name", required = false) @RequestParam(required = false) String licenseName) {
//
//        // 사용자 인증
//        userService.checkApiUserAuth(authorization);
//        Map<String, Object> resultMap = new HashMap<String, Object>();
//
//        try {
//            List<Map<String, Object>> content = apiOssService.getLicenseInfo(licenseName);
//            if (content.size() == 0) {
//                return responseService.errorResponse(HttpStatus.NOT_FOUND, "license not found");
//            }
//            resultMap.put("content", content);
//            return ResponseEntity.ok(resultMap);
//        } catch (Exception e) {
//            return responseService.errorResponse(HttpStatus.INTERNAL_SERVER_ERROR,
//                    CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, CoConstDef.CD_OPEN_API_UNKNOWN_ERROR_MESSAGE));
//        }
//    }

    @InternalApi
    @ApiOperation(value = "OSS 등록 또는 수정", notes = "관리자 전용 API입니다. OSS Master를 등록하거나 ossId가 있으면 기존 OSS를 수정합니다.")
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "성공",
                    response = Map.class,
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"ossMaster\":{\"ossId\":\"101\",\"ossCommonId\":\"51\",\"ossName\":\"sample-oss\",\"ossVersion\":\"1.0.0\",\"homepage\":\"https://example.org/sample-oss\",\"downloadLocation\":\"https://github.com/example/sample-oss/archive/v1.0.0.tar.gz\",\"licenseName\":\"Apache-2.0\",\"deactivateFlag\":\"N\",\"comment\":\"Registered through API\"},\"ossId\":\"101\",\"ossCommonId\":\"51\",\"isNew\":true,\"isNewVersion\":false,\"isChangedName\":false,\"isDeactivateFlag\":false,\"isActivateFlag\":false,\"resCd\":\"00\"}"))
            ),
           
            @ApiResponse(
                    code = 403,
                    message = "권한 없음 - 관리자 아님\n\n",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"message\": \"You do not have permission.\"}"))
            )
    })
    @PostMapping(value = {APIV2.FOSSLIGHT_API_OSS_REGISTER})
    public ResponseEntity<Map<String, Object>> registerOss(
            @ApiParam(hidden=true) @RequestHeader String authorization,
            @ApiParam(value = "OSS Master", required = true) @RequestBody(required = true) OssMaster ossMaster) {

        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=POST api=/api/v2{} actor={}",
                APIV2.FOSSLIGHT_API_OSS_REGISTER, userInfo.getUserId());
        if (userService.isAdmin(authorization)) {
            Map<String, Object> resultMap = new HashMap<String, Object>();
            resultMap = ossService.saveOss(ossMaster);
            resultMap = ossService.sendMailForSaveOss(resultMap);
            return ResponseEntity.ok(resultMap);
        }
        return responseService.errorResponse(HttpStatus.FORBIDDEN,
                CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, CoConstDef.CD_OPEN_API_PERMISSION_ERROR_MESSAGE));
    }
    
    @InternalApi
    @ApiOperation(value = "OSS Download Location 정제", notes = "관리자 전용 API입니다. URL 형식 정리, 중복 제거, PURL 생성, GitHub 우선순위 재정렬 중 선택한 작업을 실행합니다. doUpdateFlag=N이면 결과만 확인합니다.")
    @ApiResponses({
            @ApiResponse(
                    code = 200,
                    message = "성공",
                    response = Map.class,
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = OssApiExampleConstants.OSS_DOWNLOAD_LOCATION_REFINE_SUCCESS_EXAMPLE))
            ),
            @ApiResponse(code = 400, message = "필수 doUpdateFlag 또는 refineType 누락", examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"error\":\"Bad Request\",\"message\":\"'refineType' parameter is missing or misspelled\"}"))),
            @ApiResponse(
                    code = 403,
                    message = "권한 없음 / 서버 내부 오류 - 관리자 아님 ⚠️\n\n",
                    examples = @Example(value = @ExampleProperty(mediaType = "application/json", value = "{\"message\": \"You do not have permission.\"}"))
            )
    })
	@GetMapping(value = {APIV2.FOSSLIGHT_API_OSS_REFINE_DOWNLOAD_LOCATION})
    public ResponseEntity<Map<String, Object>> refineOssDownloadLocation(
            @ApiParam(hidden=true) @RequestHeader String authorization,
    		@ApiParam(value = "OSS Name", required = false) @RequestParam(required = false) String ossName,
    		@ApiParam(value = "Do Update Database", required = true, defaultValue = "N", allowableValues = "N,Y") @RequestParam(required = true) String doUpdateFlag,
    		@ApiParam(value = "Refine Type", required = true, allowableValues = "0.UPDATE DOWNLOAD LOCATION FORMAT,1.REMOVE DUPLICATED DOWNLOAD LOCATION,2.PUT PURL,3.REMOVE DUPLICATED PURL,4.REORDER GITHUB PRIORITY,5.REFINE ALL") @RequestParam(required = true) String refineType){
		
		// 사용자 인증
        T2Users userInfo = userService.checkApiUserAuth(authorization);
        auditLog.info("AUDIT event=API_ACCESS method=GET api=/api/v2{} actor={}",
                APIV2.FOSSLIGHT_API_OSS_REFINE_DOWNLOAD_LOCATION, userInfo.getUserId());
		if (!userService.isAdmin(authorization)) {
			return responseService.errorResponse(HttpStatus.FORBIDDEN,
					CoCodeManager.getCodeString(CoConstDef.CD_OPEN_API_MESSAGE, CoConstDef.CD_OPEN_API_PERMISSION_ERROR_MESSAGE));
		}
		return ResponseEntity.ok(refineOssService.refineDownloadLocation(ossName, refineType, "Y".equalsIgnoreCase(doUpdateFlag)));
    }
}
