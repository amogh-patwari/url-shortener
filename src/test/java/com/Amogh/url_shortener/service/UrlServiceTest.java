package com.Amogh.url_shortener.service;

import com.Amogh.url_shortener.entity.Url;
import com.Amogh.url_shortener.exception.InvalidShortCodeException;
import com.Amogh.url_shortener.exception.UrlNotFoundException;
import com.Amogh.url_shortener.repository.UrlRepository;
import org.hashids.Hashids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    private static final String SALT = "test-salt";

    @Mock
    private UrlRepository urlRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @InjectMocks
    private UrlService urlService;

    // Same salt and length as the service, so the test can compute the expected codes itself.
    private final Hashids hashids = new Hashids(SALT, 6);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(urlService, "salt", SALT);
        urlService.init();
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }
    @Test
    void shorten_savesUrlAndReturnsCodeForSavedId() {
        // the fake repository pretends Postgres assigned id = 1
        when(urlRepository.save(any(Url.class))).thenAnswer(invocation -> {
            Url saved = invocation.getArgument(0);
            saved.setId(1L);
            return saved;
        });

        String code = urlService.shorten("https://example.com");

        assertEquals(hashids.encode(1L), code);
    }
    @Test
    void resolve_cacheHit_returnsCachedUrlWithoutHittingDatabase() {
        String code = hashids.encode(1L);
        when(valueOps.get("url:" + code)).thenReturn("https://example.com");

        String result = urlService.resolve(code);

        assertEquals("https://example.com", result);
        verifyNoInteractions(urlRepository);
    }
    @Test
    void resolve_cacheMiss_readsDatabaseAndCachesResult() {
        String code = hashids.encode(1L);
        when(valueOps.get("url:" + code)).thenReturn(null);

        Url url = new Url();
        url.setId(1L);
        url.setOriginalUrl("https://example.com");
        when(urlRepository.findById(1L)).thenReturn(Optional.of(url));

        String result = urlService.resolve(code);

        assertEquals("https://example.com", result);
        verify(valueOps).set("url:" + code, "https://example.com", Duration.ofHours(24));
    }

    @Test
    void resolve_invalidCode_throwsInvalidShortCodeException() {
        assertThrows(InvalidShortCodeException.class,
                () -> urlService.resolve("!!!!"));

        verifyNoInteractions(urlRepository, redisTemplate);
    }

    @Test
    void resolve_codeNotInDatabase_throwsNotFoundAndDoesNotCache() {
        String code = hashids.encode(999L);
        when(valueOps.get("url:" + code)).thenReturn(null);
        when(urlRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(UrlNotFoundException.class,
                () -> urlService.resolve(code));

        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void resolve_redisDown_fallsBackToDatabase() {
        String code = hashids.encode(1L);
        when(valueOps.get(anyString()))
                .thenThrow(new RedisConnectionFailureException("redis is down"));
        doThrow(new RedisConnectionFailureException("redis is down"))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));

        Url url = new Url();
        url.setId(1L);
        url.setOriginalUrl("https://example.com");
        when(urlRepository.findById(1L)).thenReturn(Optional.of(url));

        String result = urlService.resolve(code);

        assertEquals("https://example.com", result);
    }

}