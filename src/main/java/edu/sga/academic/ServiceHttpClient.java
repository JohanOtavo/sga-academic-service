package edu.sga.academic;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Bounded, reusable HTTP transport for synchronous calls to sibling services. */
public final class ServiceHttpClient {
    private static final JdkClientHttpRequestFactory REQUEST_FACTORY = createRequestFactory();

    private ServiceHttpClient() {}

    public static RestClient create(String baseUrl) {
        return RestClient.builder().baseUrl(baseUrl).requestFactory(REQUEST_FACTORY).build();
    }

    private static JdkClientHttpRequestFactory createRequestFactory() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(client);
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        return requestFactory;
    }
}
