package oss.fosslight.api.dto;

import static oss.fosslight.common.CommonFunction.isEmpty;

import lombok.Builder;
import lombok.Data;
import oss.fosslight.domain.OssComponents;

@Data
@Builder
public class SecurityExportItemDto {
    private String ossName;
    private String ossVersion;
    private String score;
    private String vulnerabilityId;
    private String publDate;
    private String modiDate;
    private String vulnSummary;
    private String vulnerabilityResolution;
    private String vulnerabilityLink;
    private String officialPatchLink;
    private String securityPatchLink;
    private String securityComments;
    private String cpeName;
    private String verStartEndRange;
    private String gridId;

    public static SecurityExportItemDto from(OssComponents item) {
        boolean withoutVersion = isEmpty(item.getOssVersion());
        return SecurityExportItemDto.builder()
                .ossName(toEmpty(item.getOssName()))
                .ossVersion(toEmpty(item.getOssVersion()))
                .score(toEmpty(item.getCvssScore()))
                .vulnerabilityId(withoutVersion ? "" : toEmpty(item.getCveId()))
                .publDate(withoutVersion ? "" : toEmpty(item.getPublDate()))
                .modiDate(toEmpty(item.getModiDate()))
                .vulnSummary(toEmpty(item.getVulnSummary()))
                .vulnerabilityResolution(withoutVersion ? "" : toEmpty(item.getVulnerabilityResolution()))
                .vulnerabilityLink(toEmpty(item.getVulnerabilityLink()))
                .officialPatchLink(withoutVersion ? "" : toEmpty(item.getOfficialPatchLink()))
                .securityPatchLink(withoutVersion ? "" : toEmpty(item.getSecurityPatchLink()))
                .securityComments(toEmpty(item.getSecurityComments()))
                .cpeName(withoutVersion ? "" : toEmpty(item.getCpeName()))
                .verStartEndRange(withoutVersion ? "" : toEmpty(item.getVerStartEndRange()))
                .gridId(toEmpty(item.getGridId()))
                .build();
    }

    private static String toEmpty(String value) {
        return value == null ? "" : value;
    }
}
