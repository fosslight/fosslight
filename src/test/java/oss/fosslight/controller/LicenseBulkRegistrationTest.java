/*
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class LicenseBulkRegistrationTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new LicenseController())
            .setViewResolvers(new InternalResourceViewResolver("/templates/", ".html"))
            .build();

    @Test
    void servesBulkRegistrationAsHtml() throws Exception {
        mvc.perform(get("/license/licenseBulkReg").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(view().name("license/licenseBulkReg"));
    }

    @Test
    void rejectsJsonRequestsForTheHtmlPage() throws Exception {
        mvc.perform(get("/license/licenseBulkReg").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    void submittingWithoutAnUploadedFileReportsFailure() throws Exception {
        mvc.perform(post("/license/bulkRegAjax")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[]"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.res").value(false));
    }
}
