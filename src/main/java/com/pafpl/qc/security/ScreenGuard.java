package com.pafpl.qc.security;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.domain.Screen;
import com.pafpl.qc.monitoring.ErrorMetrics;
import com.pafpl.qc.service.ScreenAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.EnumSet;
import java.util.Set;

/**
 * Enforces the screen switches on the API, so a switched-off screen cannot be used by typing its address or from a
 * page left open: each call belongs to one or more screens, and the user needs at least one of them switched on.
 */
@Configuration
public class ScreenGuard implements HandlerInterceptor, WebMvcConfigurer {

    private final ScreenAccessService access;
    private final ErrorMetrics errors;

    public ScreenGuard(ScreenAccessService access, ErrorMetrics errors) {
        this.access = access;
        this.errors = errors;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**").excludePathPatterns("/api/auth/**", "/api/dev/**", "/api/masters");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal p) || p.getRole() == Role.DEV_ADMIN) return true;
        Set<Screen> needed = screensFor(request.getMethod(), request.getRequestURI().substring(request.getContextPath().length()), request.getParameter("type"));
        if (needed.isEmpty()) return true;
        Set<Screen> allowed = access.allowed(p.getId(), p.getRole());
        if (needed.stream().anyMatch(allowed::contains)) return true;
        errors.record(request, 403, "ScreenSwitchedOff", "Screen switched off for this account");
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"This screen has been switched off for your account. Ask your dev admin.\"}");
        return false;
    }

    /** The screens a call belongs to (any one of them is enough); empty: not tied to a screen. */
    static Set<Screen> screensFor(String method, String path, String type) {
        if (path.equals("/api/dashboard")) return EnumSet.of(Screen.DASHBOARD);
        if (path.equals("/api/reports")) {
            if ("RICE".equals(type)) return EnumSet.of(Screen.RICE_REPORTS);
            if ("DRYER".equals(type)) return EnumSet.of(Screen.PARABOIL_REPORTS);
            return EnumSet.of(Screen.RICE_REPORTS, Screen.PARABOIL_REPORTS);
        }
        if (path.startsWith("/api/rice-reports")) return reportScreens(method, path.substring("/api/rice-reports".length()), Screen.RICE_ENTRY, Screen.RICE_REPORTS);
        if (path.startsWith("/api/dryer-reports")) return reportScreens(method, path.substring("/api/dryer-reports".length()), Screen.PARABOIL_ENTRY, Screen.PARABOIL_REPORTS);
        if (path.startsWith("/api/samples/report")) return EnumSet.of(Screen.SAMPLE_REPORT);
        if (path.equals("/api/samples") && "POST".equals(method)) return EnumSet.of(Screen.SAMPLE_COLLECTION);
        if (path.startsWith("/api/samples")) return EnumSet.of(Screen.SAMPLES, Screen.SAMPLE_COLLECTION);
        if (path.startsWith("/api/catalog/units") || path.startsWith("/api/catalog/lines") || path.startsWith("/api/catalog/varieties") || path.startsWith("/api/catalog/sources")) return EnumSet.of(Screen.CATALOG, Screen.SETTINGS);
        if (path.startsWith("/api/catalog/")) return EnumSet.of(Screen.CATALOG);
        if (path.startsWith("/api/admin/users")) return EnumSet.of(Screen.USERS);
        if (path.startsWith("/api/admin/")) return EnumSet.of(Screen.SETTINGS);
        return EnumSet.noneOf(Screen.class);
    }

    private static Set<Screen> reportScreens(String method, String rest, Screen entry, Screen reports) {
        // Recording (load the day's report, save, submit) belongs to the entry screen; opening, downloading,
        // reopening or deleting one report can also be done from the reports screen.
        if (rest.isEmpty() || rest.endsWith("/submit")) return EnumSet.of(entry);
        return EnumSet.of(entry, reports);
    }
}
