/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package oss.fosslight.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import oss.fosslight.CoTopComponent;
import oss.fosslight.api.dto.GetOSSDetailsDto;
import oss.fosslight.api.dto.LicenseDto;
import oss.fosslight.api.dto.ListOssDto;
import oss.fosslight.api.dto.ListOssSearchDto;
import oss.fosslight.api.dto.OssDto;
import oss.fosslight.api.dto.OssSearchDto;
import oss.fosslight.api.dto.OssSearchVersionDto;
import oss.fosslight.common.CommonFunction;
import oss.fosslight.domain.OssLicense;
import oss.fosslight.repository.ApiOssMapper;
import oss.fosslight.repository.OssMapper;
import oss.fosslight.service.ApiOssService;
import oss.fosslight.service.FileService;
import oss.fosslight.service.HistoryService;
import oss.fosslight.service.OssService;
import oss.fosslight.util.ExcelDownLoadUtil;
import oss.fosslight.util.StringUtil;

import javax.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
public class ApiOssServiceImpl extends CoTopComponent implements ApiOssService {

	/** The api oss mapper. */
	@Autowired ApiOssMapper apiOssMapper;

	@Autowired OssService ossService;

	@Autowired HistoryService historyService;

    @Autowired OssMapper ossMapper;

    @Autowired FileService fileService;

    private String RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX;

    @PostConstruct
    public void setResourcePathPrefix() {
        RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX = CommonFunction.emptyCheckProperty("export.template.path", "/template");
    }

    @Override
    public List<Map<String, Object>> getOssInfo(Map<String, Object> paramMap) {
        String rtnOssName = apiOssMapper.getOssName((String) paramMap.get("ossName"));

        if (!StringUtil.isEmpty(rtnOssName)) {
            paramMap.replace("ossName", rtnOssName);
        }

        return apiOssMapper.getOssInfo(paramMap);
    }

    @Override
    public List<Map<String, Object>> getOssInfoByDownloadLocation(String downloadLocation) {
        return apiOssMapper.getOssInfoByDownloadLocation(downloadLocation);
    }

    @Override
    public List<Map<String, Object>> getLicenseInfo(String licenseName) {
        return apiOssMapper.getLicenseInfo(licenseName);
    }


    public String[] getOssNickNameListByOssName(String ossName) {
        List<String> nickList = null;
        if (!StringUtil.isEmpty(ossName)) {
            nickList = apiOssMapper.selectOssNicknameList(ossName);
            if (nickList != null) {
                nickList = nickList.stream()
                        .filter(CommonFunction.distinctByKey(nick -> nick.trim().toUpperCase()))
                        .collect(Collectors.toList());
            }
        }

        nickList = (nickList != null ? nickList : Collections.emptyList());
        return nickList.toArray(new String[nickList.size()]);
    }

    @Override
    public ListOssDto.Result listOss(ListOssDto.Request request) {
        return listOss(request, false);
    }

    @Override
    public ListOssDto.Result listV2Oss(ListOssDto.Request request) {
        return listOss(request, true);
    }

    private ListOssDto.Result listOss(ListOssDto.Request request, boolean v2Fields) {
        var ossMaster = request.toOssMaster();
        boolean hasCveId = request.getCveId() != null && !request.getCveId().isEmpty();
        boolean hasOssId = request.getOssId() != null && !request.getOssId().isEmpty();
        request.setVersionCheck(!hasCveId && !hasOssId);
        var list = apiOssMapper.selectOssList(request);

        List<String> multiOssList = hasCveId || hasOssId
                ? new java.util.ArrayList<>()
                : ossMapper.selectMultiOssList(ossMaster);
        multiOssList.replaceAll(String::toUpperCase);

        var rows = list.stream().flatMap(oss -> {
            if (!multiOssList.contains(oss.getOssName().toUpperCase())) {
                return Stream.of(oss);
            }
            var query = request.toBuilder()
                    .ossName(oss.getOssName())
                    .ossId(oss.getOssId())
                    .build()
                    .toOssMaster();
            var sublist = apiOssMapper.selectOssSubList(query);
            return sublist.stream().sorted(Comparator.comparing(OssDto::getOssId).reversed());
        }).collect(Collectors.toList());

        if (v2Fields) {
            addV2OssFields(rows);
        } else {
            applyLicenseExpression(rows);
        }

        return ListOssDto.Result.builder()
                .list(rows)
                .totalCount(rows.size())
                .build();
    }

    @Override
    public ListOssSearchDto.Result searchV2Oss(ListOssDto.Request request) {
        request.setVersionCheck(false);
        int totalCount = apiOssMapper.countOssSearchCommonIds(request);
        List<String> commonIds = totalCount == 0
                ? Collections.emptyList()
                : apiOssMapper.selectOssSearchCommonIds(request);
        if (commonIds == null || commonIds.isEmpty()) {
            return ListOssSearchDto.Result.builder()
                    .list(Collections.emptyList())
                    .totalCount(totalCount)
                    .build();
        }

        ListOssDto.Request versionQuery = request.toBuilder()
                .ossCommonIds(commonIds)
                .build();
        versionQuery.setPage(1);
        versionQuery.setCountPerPage(0);
        versionQuery.setVersionCheck(false);
        List<OssDto> rows = apiOssMapper.selectOssList(versionQuery);
        if (rows == null) {
            rows = Collections.emptyList();
        }
        addV2OssFields(rows);
        Map<String, List<String>> versionAliases = loadVersionAliases(rows);

        Map<String, OssSearchDto> groups = new LinkedHashMap<>();
        for (String commonId : commonIds) {
            groups.put(commonId, null);
        }
        for (OssDto oss : rows) {
            if (oss.getOssCommonId() == null || !groups.containsKey(oss.getOssCommonId())) {
                continue;
            }
            OssSearchDto group = groups.get(oss.getOssCommonId());
            if (group == null) {
                group = toOssSearchDto(oss);
                groups.put(oss.getOssCommonId(), group);
            }
            group.getVersions().add(toOssSearchVersionDto(oss, versionAliases.getOrDefault(oss.getOssId(), Collections.emptyList())));
        }

        List<OssSearchDto> list = groups.values().stream()
                .filter(group -> group != null)
                .collect(Collectors.toList());
        return ListOssSearchDto.Result.builder()
                .list(list)
                .totalCount(totalCount)
                .build();
    }

    private static OssSearchDto toOssSearchDto(OssDto oss) {
        OssSearchDto common = new OssSearchDto();
        common.setOssCommonId(oss.getOssCommonId());
        common.setOssName(oss.getOssName());
        common.setDownloadLocation(oss.getDownloadUrls());
        common.setHomepage(oss.getHomepageUrl());
        common.setDescription(oss.getDescription());
        common.setImportantNotes(oss.getImportantNotes());
        common.setNicknameList(oss.getNicknameList());
        return common;
    }

    private Map<String, List<String>> loadVersionAliases(List<OssDto> rows) {
        Map<String, List<String>> aliases = new LinkedHashMap<>();
        if (rows == null || rows.isEmpty()) {
            return aliases;
        }
        List<String> ossIdList = rows.stream()
                .map(OssDto::getOssId)
                .filter(ossId -> ossId != null && !ossId.isEmpty())
                .distinct()
                .collect(Collectors.toList());
        if (ossIdList.isEmpty()) {
            return aliases;
        }
        List<HashMap<String, Object>> aliasRows = apiOssMapper.selectOssVersionAliasList(ossIdList);
        if (aliasRows == null) {
            return aliases;
        }
        for (HashMap<String, Object> aliasRow : aliasRows) {
            if (aliasRow == null) {
                continue;
            }
            Object ossIdValue = aliasRow.get("ossId");
            if (ossIdValue == null) {
                ossIdValue = aliasRow.get("OSS_ID");
            }
            Object aliasValue = aliasRow.get("ossVersionAlias");
            if (aliasValue == null) {
                aliasValue = aliasRow.get("OSS_VERSION_ALIAS");
            }
            if (ossIdValue == null || aliasValue == null) {
                continue;
            }
            String alias = String.valueOf(aliasValue).trim();
            if (alias.isEmpty()) {
                continue;
            }
            aliases.computeIfAbsent(String.valueOf(ossIdValue), key -> new ArrayList<>()).add(alias);
        }
        return aliases;
    }

    private static OssSearchVersionDto toOssSearchVersionDto(OssDto oss, List<String> ossVersionAlias) {
        OssSearchVersionDto version = new OssSearchVersionDto();
        version.setOssVersionId(oss.getOssVersionId());
        version.setOssVersion(oss.getOssVersion());
        version.setOssVersionAlias(ossVersionAlias == null ? new ArrayList<>() : new ArrayList<>(ossVersionAlias));
        version.setOssTypeMap(oss.getOssTypeMap());
        version.setLicenseName(oss.getLicenseName());
        version.setLicenseType(oss.getLicenseType());
        version.setDeclaredLicense(oss.getDeclaredLicense());
        version.setDetectedLicense(oss.getDetectedLicense());
        version.setCreator(oss.getCreator());
        version.setCreated(oss.getCreated());
        version.setModifier(oss.getModifier());
        version.setModified(oss.getModified());
        version.setObligationTypeMap(oss.getObligationTypeMap());
        version.setCopyright(oss.getCopyright());
        version.setAttribution(oss.getAttribution());
        return version;
    }

    public String getOssExcel(ListOssDto.Request request) throws Exception {
        var ossList = listOss(request).list;
        var dataStr = toJson(ossList);
        var downloadId = ExcelDownLoadUtil.getExcelDownloadId(
                "lite-oss",
                dataStr,
                RESOURCE_PUBLIC_DOWNLOAD_EXCEL_PATH_PREFIX
        );
        return downloadId;
    }

    public List<OssDto> listRecentOss(int limit) {
        var rows = apiOssMapper.selectRecentOss(limit);
        return addLicenseInfo(rows);
    }

    public List<OssDto> listNameSearchResult(String query, int limit) {
        var ossQuery = ListOssDto.Request.builder()
                .ossName(query)
                .build();
        ossQuery.setLimit(limit);
        ossQuery.setVersionCheck(true);
        var rows = apiOssMapper.selectOssList(ossQuery);
        return addLicenseInfo(rows);
    }

    public GetOSSDetailsDto.Result getOss(String id) {
        var oss = apiOssMapper.selectOssById(id);

        var idList = Collections.singletonList(oss.getOssId());
        List<LicenseDto> licenseList = apiOssMapper.selectOssLicenseList(idList);
        oss.setLicenses(licenseList);

        var vulnerabilityList = apiOssMapper.getOssVulnerabilityList(oss.getOssId());
        oss.setVulnerabilities(vulnerabilityList);

        var nicknames = apiOssMapper.selectOssNicknameList(oss.getOssName());
        oss.setOssNicknames(nicknames);

        return GetOSSDetailsDto.Result
                .builder()
                .oss(oss)
                .build();
    }

    private List<OssDto> addLicenseInfo(List<OssDto> list) {
        applyLicenseExpression(list);
        return list;
    }

    private void addV2OssFields(List<OssDto> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        var ossIdList = rows.stream().map(OssDto::getOssId).collect(Collectors.toList());
        List<LicenseDto> declaredRows = apiOssMapper.selectOssLicenseList(ossIdList);
        List<LicenseDto> detectedRows = apiOssMapper.selectOssDetectedLicenseList(ossIdList);
        List<LicenseDto> declared = declaredRows == null ? Collections.emptyList() : declaredRows;
        List<LicenseDto> detected = detectedRows == null ? Collections.emptyList() : detectedRows;
        rows.forEach(oss -> {
            oss.setOssVersionId(oss.getOssId() == null ? "" : oss.getOssId());
            if (oss.getImportantNotes() == null) {
                oss.setImportantNotes("");
            }
            List<String> declaredNames = new ArrayList<>();
            List<OssLicense> expression = new ArrayList<>();
            for (LicenseDto license : declared) {
                if (!oss.getOssId().equals(license.getOssId())) {
                    continue;
                }
                OssLicense ossLicense = new OssLicense();
                ossLicense.setLicenseName(license.getLicenseName());
                ossLicense.setOssLicenseComb(license.getComb());
                expression.add(ossLicense);
                declaredNames.add(CommonFunction.makeLicenseExpression(Collections.singletonList(ossLicense)));
            }
            oss.setDeclaredLicense(declaredNames);
            oss.setLicenseName(CommonFunction.makeLicenseExpression(expression));
            List<String> detectedNames = new ArrayList<>();
            for (LicenseDto license : detected) {
                if (oss.getOssId().equals(license.getOssId())) {
                    OssLicense one = new OssLicense();
                    one.setLicenseName(license.getLicenseName());
                    detectedNames.add(CommonFunction.makeLicenseExpression(Collections.singletonList(one)));
                }
            }
            oss.setDetectedLicense(detectedNames);
        });
    }

    private void applyLicenseExpression(List<OssDto> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        var ossIdList = rows.stream().map(OssDto::getOssId).collect(Collectors.toList());
        List<LicenseDto> licenseRows = apiOssMapper.selectOssLicenseList(ossIdList);
        List<LicenseDto> licenseList = licenseRows == null ? Collections.emptyList() : licenseRows;
        rows.forEach(oss -> {
            oss.setImportantNotes(null);
            var licensesForOss = licenseList.stream()
                    .filter(license -> license.getOssId().equals(oss.getOssId()))
                    .map(license -> {
                        var ossLicense = new OssLicense();
                        ossLicense.setLicenseName(license.getLicenseName());
                        ossLicense.setOssLicenseComb(license.getComb());
                        return ossLicense;
                    }).collect(Collectors.toList());
            oss.setLicenseName(CommonFunction.makeLicenseExpression(licensesForOss));
        });
    }
}
