package com.jg.sistema.movie.infrastructure.persistence;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.jg.sistema.movie.application.port.out.CloudStorePort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class CloudinaryAdapter implements CloudStorePort {

    private static final Pattern VERSION_SEGMENT = Pattern.compile("^v\\d+$");
    private static final Pattern TRANSFORM_SEGMENT = Pattern.compile("^[a-z]{1,2}_[^/]+$");

    private final Cloudinary cloudinary;

    @Override
    public Map upload(Object file, Map params) throws IOException {
        if(params == null || params.isEmpty()) return cloudinary.uploader().upload(file, ObjectUtils.emptyMap());
        return cloudinary.uploader().upload(file, params);
    }

    @Override
    public void delete(String publicIdOrUrl) throws IOException {
        String publicId = extractPublicId(publicIdOrUrl);
        if (publicId == null) {
            if (publicIdOrUrl != null && !publicIdOrUrl.isBlank()) {
                log.warn("Skipping Cloudinary delete: could not extract public_id from poster reference");
            }
            return;
        }
        cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("resource_type", "image", "invalidate", true));
    }

    public static String extractPublicId(String publicIdOrUrl) {
        if (publicIdOrUrl == null || publicIdOrUrl.isBlank()) {
            return null;
        }
        String trimmed = publicIdOrUrl.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            String normalized = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
            return normalized.isBlank() ? null : normalized;
        }

        String path;
        try {
            path = URI.create(trimmed).getPath();
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (path == null) {
            return null;
        }

        int uploadIdx = path.indexOf("/upload/");
        if (uploadIdx < 0) {
            return null;
        }

        String afterUpload = path.substring(uploadIdx + "/upload/".length());
        String[] rawSegments = afterUpload.split("/");
        List<String> segments = new ArrayList<>();
        for (String seg : rawSegments) {
            if (!seg.isEmpty()) {
                segments.add(seg);
            }
        }
        if (segments.isEmpty()) {
            return null;
        }

        int startIdx = 0;
        if (segments.get(0).startsWith("s--") && segments.get(0).endsWith("--")) {
            startIdx = 1;
        }

        int versionIdx = -1;
        for (int i = startIdx; i < segments.size() - 1; i++) {
            if (VERSION_SEGMENT.matcher(segments.get(i)).matches()) {
                versionIdx = i;
                break;
            }
        }

        if (versionIdx >= 0) {
            startIdx = versionIdx + 1;
        } else {
            while (startIdx < segments.size() - 1 && isTransformationSegment(segments.get(startIdx))) {
                startIdx++;
            }
        }

        if (startIdx >= segments.size()) {
            return null;
        }

        String joined = String.join("/", segments.subList(startIdx, segments.size()));
        int lastSlash = joined.lastIndexOf('/');
        int lastDot = joined.lastIndexOf('.');
        String publicId = (lastDot > lastSlash) ? joined.substring(0, lastDot) : joined;
        return publicId.isBlank() ? null : publicId;
    }

    private static boolean isTransformationSegment(String segment) {
        return segment.contains(",") || TRANSFORM_SEGMENT.matcher(segment).matches();
    }
}
