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
import oss.fosslight.api.dto.OssDto;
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
        request.setVersionCheck(!hasCveId);
        var list = apiOssMapper.selectOssList(request);

        List<String> multiOssList = hasCveId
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
        List<OssDto> noteRows = apiOssMapper.selectOssImportantNotes(ossIdList);
        Map<String, String> notes = new HashMap<>();
        if (noteRows != null) {
            for (OssDto note : noteRows) {
                notes.put(note.getOssId(), note.getImportantNotes() == null ? "" : note.getImportantNotes());
            }
        }
        rows.forEach(oss -> {
            oss.setOssVersionId(oss.getOssId() == null ? "" : oss.getOssId());
            oss.setImportantNotes(notes.getOrDefault(oss.getOssId(), ""));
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
