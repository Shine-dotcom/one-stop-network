package com.example.one_stop_network.evaluation.material;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * 调用独立 Python 水印服务（Pillow / pypdf / reportlab）。
 * 业务代码只依赖该客户端，后续替换为对象存储侧水印或其它实现不影响上传流程。
 */
@Component
public class WatermarkClient {
    public record Content(String studentName, String studentNumber, String className,
                          String academicYear, String term, String submittedAt, String extraText,
                          String label) {
        public Content(String studentName, String studentNumber, String className,
                       String academicYear, String term, String submittedAt, String extraText) {
            this(studentName, studentNumber, className, academicYear, term, submittedAt, extraText, null);
        }
    }
    public record Style(String position, int opacity, int fontSize, int angle, String color, int tileGap) {}
    public record Result(byte[] bytes, String contentType, String extension) {}

    private final RestClient rest;
    private final ObjectMapper mapper;
    private final String token;

    public WatermarkClient(RestClient.Builder builder, ObjectMapper mapper,
                           @Value("${app.watermark.service-url:http://127.0.0.1:8099}") String serviceUrl,
                           @Value("${app.watermark.token:}") String token,
                           @Value("${app.watermark.connect-timeout-ms:3000}") long connectTimeoutMs,
                           @Value("${app.watermark.read-timeout-ms:30000}") long readTimeoutMs) {
        var httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.rest = builder.clone().baseUrl(serviceUrl).requestFactory(factory).build();
        this.mapper = mapper;
        this.token = token == null ? "" : token.trim();
    }

    public Result apply(byte[] original, Content content, Style style) {
        String contentHeader;
        String styleHeader;
        try {
            contentHeader = encode(content);
            styleHeader = encode(style);
        } catch (Exception ex) {
            throw new WatermarkException(500, "水印参数序列化失败");
        }
        try {
            var request = rest.post().uri("/watermark")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .accept(MediaType.APPLICATION_OCTET_STREAM)
                    .header("X-Watermark-Content", contentHeader)
                    .header("X-Watermark-Style", styleHeader);
            if (!token.isEmpty()) request.header("X-Watermark-Token", token);
            ResponseEntity<byte[]> response = request.body(original).retrieve().toEntity(byte[].class);
            byte[] bytes = response.getBody();
            if (bytes == null || bytes.length == 0) throw new WatermarkException(502, "水印服务返回空结果，请重新上传");
            String contentType = response.getHeaders().getFirst("X-Content-Type");
            String extension = response.getHeaders().getFirst("X-Extension");
            if (contentType == null || extension == null) throw new WatermarkException(502, "水印服务响应缺少元数据");
            return new Result(bytes, contentType, extension);
        } catch (RestClientResponseException ex) {
            throw new WatermarkException(ex.getStatusCode().value(), errorMessage(ex));
        } catch (ResourceAccessException ex) {
            throw new WatermarkException(503, "水印服务暂不可用，请稍后重新上传");
        }
    }

    private String encode(Object payload) throws Exception {
        String json = mapper.writeValueAsString(payload);
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private String errorMessage(RestClientResponseException ex) {
        String body = ex.getResponseBodyAsString();
        try {
            JsonNode node = mapper.readTree(body);
            if (node != null && node.hasNonNull("error")) return node.get("error").asText();
        } catch (Exception ignored) {
            // 非 JSON 响应走下面的兜底文案。
        }
        return ex.getStatusCode().value() == 415 ? "材料仅支持 PNG、JPEG 和 PDF" : "水印生成失败，请检查材料后重新上传";
    }
}
