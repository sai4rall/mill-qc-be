package com.pafpl.qc.monitoring;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * GET /actuator/version — which backend is running: the version from pom.xml, and the Jenkins build, git commit and
 * Docker image it was built as (passed into the image by the Jenkinsfile; "unknown" for a local build).
 */
@Component
@Endpoint(id = "version")
public class VersionEndpoint {

    private final Map<String, Object> version = new LinkedHashMap<>();

    public VersionEndpoint(ObjectProvider<BuildProperties> build,
                           @Value("${spring.application.name:qc-backend}") String name,
                           @Value("${APP_BUILD:unknown}") String buildNumber,
                           @Value("${APP_COMMIT:unknown}") String commit,
                           @Value("${APP_IMAGE:unknown}") String image) {
        BuildProperties b = build.getIfAvailable();
        version.put("application", name);
        version.put("version", b == null ? "unknown" : b.getVersion());
        version.put("build", buildNumber);
        version.put("commit", commit);
        version.put("image", image);
        Instant time = b == null ? null : b.getTime();
        version.put("builtAt", time == null ? "unknown" : time.toString());
        version.put("java", System.getProperty("java.version"));
    }

    @ReadOperation
    public Map<String, Object> version() {
        return version;
    }
}
