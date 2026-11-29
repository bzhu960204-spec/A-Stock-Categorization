package com.stockcard.controller;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.service.AppShutdown;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ShutdownController.class)
class ShutdownControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AppShutdown shutdown;

    @Test
    void localRequestStartsTheShutdownAndReturnsThePid() throws Exception {
        doReturn(true).when(shutdown).request();
        doReturn(4242L).when(shutdown).pid();

        mvc.perform(post("/api/admin/shutdown").with(r -> {
                    r.setRemoteAddr("127.0.0.1");
                    return r;
                }))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.pid").value(4242))
                .andExpect(jsonPath("$.message").value("正在关闭"));
        verify(shutdown).request();
    }

    @Test
    void remoteOrProxiedRequestsAreRefused() throws Exception {
        mvc.perform(post("/api/admin/shutdown").with(r -> {
                    r.setRemoteAddr("192.168.1.20");
                    return r;
                }))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/shutdown")
                        .with(r -> {
                            r.setRemoteAddr("127.0.0.1");
                            return r;
                        })
                        .header("X-Forwarded-For", "192.168.1.20"))
                .andExpect(status().isForbidden());
        verify(shutdown, never()).request();
    }

    @Test
    void secondRequestReportsTheShutdownInProgress() throws Exception {
        doReturn(false).when(shutdown).request();

        mvc.perform(post("/api/admin/shutdown").with(r -> {
                    r.setRemoteAddr("::1");
                    return r;
                }))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value("已在关闭中"));
    }
}
