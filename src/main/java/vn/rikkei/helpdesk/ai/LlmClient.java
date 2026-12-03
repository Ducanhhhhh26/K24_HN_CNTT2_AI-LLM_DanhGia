package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.common.BusinessException;

/** Thành phần gọi API Chat Completions chuẩn OpenAI với timeout và thử lại khi gặp HTTP 429. */
@Component
public class LlmClient {

    private static final long MAX_RETRY_AFTER_MILLIS = 3000L;
    private static final long DEFAULT_RETRY_AFTER_MILLIS = 1000L;

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutSeconds;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public LlmClient(
            @Value("${llm.base-url}") String baseUrl,
            @Value("${llm.api-key:}") String apiKey,
            @Value("${llm.model}") String model,
            @Value("${llm.timeout-seconds:20}") int timeoutSeconds,
            ObjectMapper objectMapper) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(this.timeoutSeconds))
                .build();
    }

    public String getModel() {
        return model;
    }

    /** Gửi cặp tin nhắn system + user tới LLM và trả về nội dung message của mô hình. */
    public String chatCompletion(String systemPrompt, String userPrompt) {
        String requestJson = buildRequestBody(systemPrompt, userPrompt);
        HttpRequest request = buildHttpRequest(requestJson);
        HttpResponse<String> response = sendWith429Retry(request);

        if (response.statusCode() != HttpStatus.OK.value()) {
            throw unavailable("Dịch vụ AI tạm thời không phản hồi (HTTP " + response.statusCode() + ")");
        }
        return extractAssistantContent(response.body());
    }

    private String buildRequestBody(String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", 0.2);
        body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw unavailable("Không tạo được yêu cầu gửi tới dịch vụ AI");
        }
    }

    private HttpRequest buildHttpRequest(String requestJson) {
        try {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException ex) {
            throw unavailable("Cấu hình địa chỉ dịch vụ AI không hợp lệ");
        }
    }

    private HttpResponse<String> sendWith429Retry(HttpRequest request) {
        HttpResponse<String> response = sendOnce(request);
        if (response.statusCode() != HttpStatus.TOO_MANY_REQUESTS.value()) {
            return response;
        }
        long waitMillis = parseRetryAfterMillis(response.headers().firstValue("Retry-After").orElse(null));
        sleepQuietly(waitMillis);
        return sendOnce(request);
    }

    private HttpResponse<String> sendOnce(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable("Yêu cầu tới dịch vụ AI bị gián đoạn");
        } catch (IOException ex) {
            throw unavailable("Không kết nối được tới dịch vụ AI hoặc quá thời gian chờ");
        }
    }

    private String extractAssistantContent(String rawResponseBody) {
        try {
            JsonNode root = objectMapper.readTree(rawResponseBody);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw unavailable("Phản hồi từ dịch vụ AI thiếu danh sách choices");
            }
            JsonNode contentNode = choices.get(0).path("message").path("content");
            return contentNode.isTextual() ? contentNode.asText() : "";
        } catch (JsonProcessingException ex) {
            throw unavailable("Phản hồi từ dịch vụ AI không đúng định dạng OpenAI JSON");
        }
    }

    private long parseRetryAfterMillis(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return DEFAULT_RETRY_AFTER_MILLIS;
        }
        try {
            long seconds = Long.parseLong(headerValue.trim());
            if (seconds <= 0) {
                return 0L;
            }
            return Math.min(seconds * 1000L, MAX_RETRY_AFTER_MILLIS);
        } catch (NumberFormatException ex) {
            return DEFAULT_RETRY_AFTER_MILLIS;
        }
    }

    private void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable("Yêu cầu tới dịch vụ AI bị gián đoạn khi chờ thử lại");
        }
    }

    private String normalizeBaseUrl(String rawUrl) {
        String trimmed = rawUrl == null ? "" : rawUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private BusinessException unavailable(String message) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", message);
    }
}
