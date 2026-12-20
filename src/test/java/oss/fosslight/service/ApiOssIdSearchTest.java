/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import oss.fosslight.api.dto.ListOssDto;
import oss.fosslight.api.dto.OssDto;
import oss.fosslight.repository.ApiOssMapper;
import oss.fosslight.repository.OssMapper;
import oss.fosslight.service.impl.ApiOssServiceImpl;

class ApiOssIdSearchTest {

    @Test
    void versionIdSearchKeepsOnlyThatVersionOfMultiLicenseOss() {
        ApiOssServiceImpl service = new ApiOssServiceImpl();
        ApiOssMapper apiOssMapper = mock(ApiOssMapper.class);
        OssMapper ossMapper = mock(OssMapper.class);
        ReflectionTestUtils.setField(service, "apiOssMapper", apiOssMapper);
        ReflectionTestUtils.setField(service, "ossMapper", ossMapper);

        OssDto version = oss("101", "multi-oss", "1.0");
        OssDto otherVersion = oss("102", "multi-oss", "2.0");
        when(apiOssMapper.selectOssList(any())).thenAnswer(invocation -> {
            ListOssDto.Request query = invocation.getArgument(0);
            assertThat(query.getOssVersionId()).isEqualTo("101");
            assertThat(query.getVersionCheck()).isFalse();
            return List.of(version);
        });
        when(ossMapper.selectMultiOssList(any())).thenReturn(List.of("multi-oss"));
        when(apiOssMapper.selectOssSubList(any())).thenReturn(List.of(version, otherVersion));

        ListOssDto.Request request = ListOssDto.Request.builder()
                .ossVersionId("101")
                .build();
        request.setPage(1);
        request.setCountPerPage(100);

        ListOssDto.Result result = service.listV2Oss(request);

        assertThat(result.list).hasSize(1);
        assertThat(result.list.get(0).getOssId()).isEqualTo("51");
        assertThat(result.list.get(0).getOssVersionId()).isEqualTo("101");
        verify(apiOssMapper, never()).selectOssSubList(any());
    }

    private static OssDto oss(String ossId, String ossName, String ossVersion) {
        OssDto oss = new OssDto();
        oss.setOssId(ossId);
        oss.setOssCommonId("51");
        oss.setOssName(ossName);
        oss.setOssVersion(ossVersion);
        return oss;
    }
}
