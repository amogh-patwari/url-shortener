package com.Amogh.url_shortener.controller;

import com.Amogh.url_shortener.exception.InvalidShortCodeException;
import com.Amogh.url_shortener.exception.UrlNotFoundException;
import com.Amogh.url_shortener.service.UrlService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UrlController.class)
class UrlControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UrlService urlService;

    @Test
    void shorten_returns201WithShortCode() throws Exception {
        when(urlService.shorten("https://example.com")).thenReturn("vKpAJk");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://example.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("vKpAJk"));

        verify(urlService).shorten("https://example.com");
    }

    @Test
    void redirect_returns302WithLocationHeader() throws Exception {
        when(urlService.resolve("vKpAJk")).thenReturn("https://example.com/long/path");

        mockMvc.perform(get("/api/vKpAJk"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/long/path"));
    }

    @Test
    void redirect_invalidCode_returns400() throws Exception {
        when(urlService.resolve("bad!"))
                .thenThrow(new InvalidShortCodeException("Invalid short code : bad!"));

        mockMvc.perform(get("/api/bad!"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid short code : bad!"));
    }

    @Test
    void redirect_unknownCode_returns404() throws Exception {
        when(urlService.resolve("abcdef"))
                .thenThrow(new UrlNotFoundException("No url found for the shortcode : abcdef"));

        mockMvc.perform(get("/api/abcdef"))
                .andExpect(status().isNotFound())
                .andExpect(content().string("No url found for the shortcode : abcdef"));
    }
}