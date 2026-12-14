package com.readsure;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"readsure.gemini.api-key="})
@AutoConfigureMockMvc
class WebSecurityTest {

    @Autowired
    MockMvc mvc;

    @Test
    void anonymousUsersAreSentToLogin() throws Exception {
        mvc.perform(get("/").accept(org.springframework.http.MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection());
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCanSeeDashboard() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCannotApprove() throws Exception {
        mvc.perform(post("/documents/1/approve").with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCannotUploadOrLoadSamples() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/upload")
                        .file(new org.springframework.mock.web.MockMultipartFile("files", "a.txt", "text/plain", "x".getBytes()))
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/samples/load").with(csrf())).andExpect(status().isForbidden());
        mvc.perform(get("/")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("upload-form"))));
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCannotUploadThroughTheApi() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/documents")
                        .file(new org.springframework.mock.web.MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/documents")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "REVIEWER")
    void reviewerCanUploadThroughTheApi() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/documents")
                        .file(new org.springframework.mock.web.MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes())))
                .andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCannotDelete() throws Exception {
        mvc.perform(post("/documents/2/delete").with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "REVIEWER")
    void reviewerCanDelete() throws Exception {
        mvc.perform(post("/documents/3/delete").with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(get("/documents")).andExpect(status().isOk());
    }

    @Test
    void iconsLoadWithoutSigningIn() throws Exception {
        for (String p : new String[]{"/favicon.ico", "/img/icon.svg", "/img/icon-180.png", "/manifest.webmanifest"}) {
            mvc.perform(get(p)).andExpect(status().isOk());
        }
    }

    @Test
    @WithMockUser(roles = "REVIEWER")
    void pagesRender() throws Exception {
        for (String p : new String[]{"/", "/documents", "/ask", "/eval", "/documents/1"}) {
            mvc.perform(get(p)).andExpect(status().isOk());
        }
    }
}
