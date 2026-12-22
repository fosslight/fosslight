/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.api.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PagingTest {

	@Test
	void offsetUsesWideArithmeticSoLargePagesDoNotWrap() {
		Paging paging = new Paging();
		paging.setPage(2);
		paging.setCountPerPage(100);
		assertThat(paging.getOffset()).isEqualTo(100L);

		paging.setPage(536870913);
		paging.setCountPerPage(1000);
		assertThat(paging.getOffset()).isEqualTo(536870912000L);
	}
}
