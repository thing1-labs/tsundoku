package org.booklore.tsundoku.security;

import lombok.RequiredArgsConstructor;
import org.booklore.config.security.SecurityUtil;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

/**
 * Where a book's file lies on the server is shown only to those who manage the library (hl-67n.75). Hidden unless an
 * answer to such a user is being written: a message pushed to several users is written in one user's request.
 */
@ControllerAdvice
@RequiredArgsConstructor
public class ServerPaths implements ResponseBodyAdvice<Object> {

    private static final String VISIBLE = ServerPaths.class.getName() + ".visible";

    private final SecurityUtil security;

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(VISIBLE, security.isAdmin() || security.canManageLibrary(), RequestAttributes.SCOPE_REQUEST);
        }
        return body;
    }

    static boolean visible() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes != null
                && Boolean.TRUE.equals(attributes.getAttribute(VISIBLE, RequestAttributes.SCOPE_REQUEST));
    }

    /** The whole path, or only its last part: the extension in it decides icons and reader. */
    public static class FullPath extends ValueSerializer<String> {
        @Override
        public void serialize(String path, JsonGenerator gen, SerializationContext context) {
            gen.writeString(visible() ? path : path.substring(path.lastIndexOf('/') + 1));
        }
    }

    /** The folder below the library's, or nothing. */
    public static class SubPath extends ValueSerializer<String> {
        @Override
        public void serialize(String path, JsonGenerator gen, SerializationContext context) {
            if (visible()) {
                gen.writeString(path);
            } else {
                gen.writeNull();
            }
        }
    }
}
