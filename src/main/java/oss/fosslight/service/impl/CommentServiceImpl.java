/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.service.impl;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import oss.fosslight.common.CoConstDef;
import oss.fosslight.domain.CoMail;
import oss.fosslight.domain.CoMailManager;
import oss.fosslight.domain.CommentsHistory;
import oss.fosslight.domain.LicenseMaster;
import oss.fosslight.common.CommonFunction;
import oss.fosslight.repository.CommentMapper;
import oss.fosslight.service.CommentService;
import oss.fosslight.service.LicenseService;
import oss.fosslight.util.StringUtil;

@Service
public class CommentServiceImpl implements CommentService {
	@Autowired LicenseService licenseService;
	@Autowired CommentMapper commentMapper;
	
	@Override
	public List<CommentsHistory> getCommentListHis(CommentsHistory bean) {
		List<CommentsHistory> commentsHistoryList = new ArrayList<>();
		if (bean.getReferenceIds() != null) {
			for (String referenceId : bean.getReferenceIds()) {
				String id = referenceId.split("-")[1];
				String referenceDiv = "";
				if (referenceId.startsWith("P")) {
					referenceDiv = "prj";
				} else {
					referenceDiv = "3rd";
				}
				
				bean.setReferenceId(id);
				bean.setReferenceDiv(referenceDiv);
				
				List<CommentsHistory> list = commentMapper.getCommentListHis(bean);
				if (CollectionUtils.isNotEmpty(list)) {
					for (CommentsHistory commentsHistory : list) {
						commentsHistory.setDashboardYn(CoConstDef.FLAG_YES);
						commentsHistory.setContents(refineCommentContentsForView(commentsHistory.getContents()));
					}
					commentsHistoryList.addAll(list);
				}
			}
			
			if (CollectionUtils.isNotEmpty(commentsHistoryList)) {
				DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
				List<CommentsHistory> sortedList = commentsHistoryList.stream()
													    .sorted(Comparator.comparing(
													        ch -> {
													            String dateStr = !StringUtils.isEmpty(ch.getModifiedDate()) ? ch.getModifiedDate() : ch.getCreatedDate();
													            return (dateStr == null || dateStr.isEmpty()) ? null : LocalDateTime.parse(dateStr, formatter);
													        },
													        Comparator.nullsLast(Comparator.reverseOrder())
													    ))
													    .limit(20)
													    .collect(Collectors.toList());
				commentsHistoryList = sortedList;
			}
		} else {
			commentsHistoryList = commentMapper.getCommentListHis(bean);
		
			for (CommentsHistory commentsHistory : commentsHistoryList) {
				if (!StringUtils.isEmpty(bean.getRecentFlag())) {
					commentsHistory.setRecentFlag(bean.getRecentFlag());
				}
				commentsHistory.setContents(refineCommentContentsForView(commentsHistory.getContents()));
				commentMapper.updateHistoryReadYn(commentsHistory);
			}
		}
		
		return commentsHistoryList;
	}
	
	@Override
	public String getUserComment(CommentsHistory bean) {
		return commentMapper.getUserComment(bean);
	}
	
	@Override
	@Transactional
	public CommentsHistory registComment(CommentsHistory commentsHistory) {
		return registComment(commentsHistory, true);
	}

	@Override
	@Transactional
	public CommentsHistory registComment(CommentsHistory bean, boolean deleteUserComment) {
		boolean isNew = StringUtil.isEmpty(bean.getCommId());
		
		if (!StringUtil.isEmpty(bean.getContents()) || !StringUtil.isEmpty(bean.getStatus())){
			String updatedContents = CommonFunction.addBlankTargetToLink(bean.getContents());
			bean.setContents(updatedContents);
			commentMapper.registComment(bean);
		}
		
		boolean isPartner = CoConstDef.CD_DTL_COMMENT_PARTNER_HIS.equals(bean.getReferenceDiv()) || CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_HIS.equals(bean.getReferenceDiv());
		
		if (deleteUserComment && isNew && (CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_HIS.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_PARTNER_HIS.equals(bean.getReferenceDiv()) 
				|| CoConstDef.CD_DTL_COMMENT_PROJECT_HIS.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_SECURITY_HIS.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_LICENSE.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_OSS.equals(bean.getReferenceDiv())
				|| CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_HIS.equals(bean.getReferenceDiv()))) {
			boolean isDel = true;
			switch (bean.getReferenceDiv()) {
				case CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_IDENTIFICATION_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PACKAGING_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_PROJECT_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_SECURITY_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_SECURITY_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_PARTNER_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PARTNER_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_LICENSE:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_LICENSE_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_OSS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_OSS_USER);
					
					break;
				case CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_HIS:
					bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_USER);
					
					break;
				default: isDel = false;
					break;
			}
			
			if (isDel && !StringUtil.isEmpty(bean.getReferenceDiv())) {
				commentMapper.deleteCommentUserTemp(bean);
			}
		}
		
		if (CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_ADDED_COMMENT.equals(bean.getMailType()) 
			|| CoConstDef.CD_MAIL_TYPE_PROJECT_SECURITY_ADDED_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_ADDED_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_PROJECT_DISTRIBUTE_ADDED_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_PARTER_ADDED_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_PROJECT_ADDED_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_PROJECT_REQUESTTOOPEN_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_OSS_ADDED_COMMENT.equals(bean.getMailType())
			|| CoConstDef.CD_MAIL_TYPE_LICENSE_ADDED_COMMENT.equals(bean.getMailType())) {
			CoMail mailBean = new CoMail(bean.getMailType());
			
			if (CoConstDef.CD_MAIL_TYPE_OSS_ADDED_COMMENT.equals(bean.getMailType())) {
				mailBean.setParamOssId(bean.getReferenceId());
				mailBean.setParamReferenceDiv(bean.getReferenceDiv());
			} else if (CoConstDef.CD_MAIL_TYPE_LICENSE_ADDED_COMMENT.equals(bean.getMailType())) {
				mailBean.setParamLicenseId(bean.getReferenceId());
				LicenseMaster licenseMaster = licenseService.getParamLicenseInfo(bean.getReferenceId(), bean.getParameter());
				if (licenseMaster != null) {
					mailBean.setParamLicenseInfo(licenseMaster);
				}
			} else {
				if (isPartner) {
					mailBean.setParamPartnerId(bean.getReferenceId());
				} else {
					mailBean.setParamPrjId(bean.getReferenceId());
				}
			}
			
			mailBean.setComment(bean.getContents());
			
			if (CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS.equals(bean.getReferenceDiv()) || CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_HIS.equals(bean.getReferenceDiv())) {
				mailBean.setStage("Identificaiton");
			} else if (CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS.equals(bean.getReferenceDiv())) {
				mailBean.setStage("Packaging");
			} else if (CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_HIS.equals(bean.getReferenceDiv())) {
				mailBean.setStage("Distribution");
			} else if (CoConstDef.CD_DTL_COMMENT_SECURITY_HIS.equals(bean.getReferenceDiv())) {
				mailBean.setStage("Security");
			}
			
			mailBean.setReceiveFlag(bean.getMailSendType());
			
			if (!StringUtil.isEmpty(bean.getContents())) {//comment 내용이 있을시만 메일 발송
				CoMailManager.getInstance().sendMail(mailBean);
			}
		}
		
		return commentMapper.getCommentInfo(bean.getCommId());
	}
	
	@Override
	public List<CommentsHistory> getCommentList(CommentsHistory commentsHistory){
		List<CommentsHistory> result = commentMapper.getCommentList(commentsHistory);
		for (CommentsHistory comment : result) {
			comment.setContents(refineCommentContentsForView(comment.getContents()));
		}
		
		return result;
	}

	private String refineCommentContentsForView(String contents) {
		if (!StringUtils.isEmpty(contents)) {
			contents = contents.replaceAll("<a(?![^>]*target=)", "<a target=\"_blank\"");
			contents = CommonFunction.resolveCommentI18nPlaceholder(contents);
		}
		return contents;
	}
	
	@Override
	@Transactional
	public int deleteComment(CommentsHistory commentsHistory) {
		CommentsHistory bean = commentMapper.getCommentInfo(commentsHistory.getCommId());
		int result = commentMapper.deleteComment(commentsHistory);
		if (result > 0 && bean != null) {
			if (bean.getReferenceDiv() != null) {
				boolean isPartner = false;
				String paramOssId = null;
				String paramLicenseId = null;
				
				switch (bean.getReferenceDiv()) {
					case CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_IDENTIFICATION_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_DELETED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PACKAGING_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_DELETED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_PROJECT_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_DELETED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_DISTRIBUTE_DELETED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_PARTNER_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PARTNER_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PARTER_DELETED_COMMENT);
						isPartner = true;
						break;
					case CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PARTER_IDENTIFICATION_DELETED_COMMENT);
						isPartner = true;
						break;
					case CoConstDef.CD_DTL_COMMENT_LICENSE:
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_LICENSE_DELETED_COMMENT);
						paramLicenseId = bean.getReferenceId();
						
						break;
					case CoConstDef.CD_DTL_COMMENT_OSS:
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_OSS_DELETED_COMMENT);
						paramOssId = bean.getReferenceId();
						
						break;
					default:
						return result;
				}
				
				CoMail mailBean = new CoMail(bean.getMailType());
				mailBean.setParamExpansion1(bean.getContents());
				mailBean.setParamExpansion2("");
				mailBean.setReceiveFlag(bean.getMailSendType());
				
				if (isPartner) {
					mailBean.setParamPartnerId(bean.getReferenceId());
				} else if (!StringUtil.isEmpty(paramLicenseId)) {
					mailBean.setParamLicenseId(paramLicenseId);
				} else if (!StringUtil.isEmpty(paramOssId)) {
					mailBean.setParamOssId(paramOssId);
				} else {
					mailBean.setParamPrjId(bean.getReferenceId());
				}
				
				CoMailManager.getInstance().sendMail(mailBean);
			}
		}
		
		return result;
	}

	@Override
	public String getContents(String commId) { return commentMapper.getContent(commId); }

	@Override
	public int updateComment(CommentsHistory bean) {
		return updateComment(bean, true);
	}
	
	@Override
	public int updateComment(CommentsHistory bean, boolean emailSendFlag) {
		CommentsHistory before = commentMapper.getCommentInfo(bean.getCommId());
		int rtn = commentMapper.updateComment(bean);
		
		if (emailSendFlag) {
			if (rtn > 0 && bean.getReferenceDiv() != null) {
				boolean isPartner = false;
				String paramOssId = null;
				String paramLicenseId = null;
				
				switch (bean.getReferenceDiv()) {
					case CoConstDef.CD_DTL_COMMENT_IDENTIFICAITON_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_IDENTIFICATION_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_IDENTIFICATION_MODIFIED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_PACKAGING_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PACKAGING_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_PACKAGING_MODIFIED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_PROJECT_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PROJECT_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_MODIFIED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_DISTRIBUTION_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PROJECT_DISTRIBUTE_MODIFIED_COMMENT);
						
						break;
					case CoConstDef.CD_DTL_COMMENT_PARTNER_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PARTNER_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PARTER_MODIFIED_COMMENT);
						isPartner = true;
						break;
					case CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_HIS:
						bean.setReferenceDiv(CoConstDef.CD_DTL_COMMENT_PARTNER_IDENTIFICATION_USER);
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_PARTER_IDENTIFICATION_MODIFIED_COMMENT);
						isPartner = true;
						break;
					case CoConstDef.CD_DTL_COMMENT_LICENSE:
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_LICENSE_MODIFIED_COMMENT);
						paramLicenseId = bean.getReferenceId();
						
						break;
					case CoConstDef.CD_DTL_COMMENT_OSS:
						bean.setMailType(CoConstDef.CD_MAIL_TYPE_OSS_MODIFIED_COMMENT);
						paramOssId = bean.getReferenceId();
						
						break;
					default:
						return rtn;
				}
				
				CoMail mailBean = new CoMail(bean.getMailType());
				mailBean.setParamExpansion1(before.getContents());
				mailBean.setParamExpansion2(bean.getContents());
				mailBean.setComment(bean.getContents());
				mailBean.setReceiveFlag(bean.getMailSendType());
				
				if (isPartner) {
					mailBean.setParamPartnerId(bean.getReferenceId());
				} else if (!StringUtil.isEmpty(paramLicenseId)) {
					mailBean.setParamLicenseId(paramLicenseId);
				} else if (!StringUtil.isEmpty(paramOssId)) {
					mailBean.setParamOssId(paramOssId);
				} else {
					mailBean.setParamPrjId(bean.getReferenceId());
				}
				
				CoMailManager.getInstance().sendMail(mailBean);
			}
		}
		
		return rtn;
	}
	
	@Override
	public int getCommentListHisCnt(CommentsHistory bean) {
		return commentMapper.getCommentListHisCnt(bean);
	}

	@Override
	public List<CommentsHistory> getMoreCommentListHis(CommentsHistory bean) {
		List<CommentsHistory> commentsHistoryList = commentMapper.getMoreCommentListHis(bean);
		
		for (CommentsHistory commentsHistory : commentsHistoryList) {
			commentMapper.updateHistoryReadYn(commentsHistory);
		}
		
		return commentsHistoryList;
	}

	@Override
	public Map<String, Object> getCommnetInfo(String commId) {
		HashMap<String, Object> map = new HashMap<String, Object>();
		
		CommentsHistory commentsHistory = commentMapper.getCommentInfo(commId);
		map.put("info", commentsHistory);
		
		return map; 
	}

	@Override
	public int checkStatusCommentsHistory(String referenceId, String referenceDiv, String status) {
		return commentMapper.checkStatusCommentsHistory(referenceId, referenceDiv, status);
	}

}
