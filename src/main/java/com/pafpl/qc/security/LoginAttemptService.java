package com.pafpl.qc.security;

import com.pafpl.qc.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Brute-force protection for /api/auth/login. Failures are counted inside a sliding window at three levels:
 * <ul>
 *   <li>account + client IP (default 5): stops guessing from one place, without locking the real user out of their own PC;</li>
 *   <li>account from anywhere (default 20): stops a guessing attack spread over many addresses;</li>
 *   <li>client IP over all accounts (default 50): stops one address trying many accounts.</li>
 * </ul>
 * Once a limit is hit, further attempts get 429 until the lock expires. A successful sign-in clears that account+IP counter;
 * a new password ({@link #forgetAccount}) clears every counter of the account.
 * The client IP is the real connection address (proxies are trusted only from {@code server.tomcat.remoteip.internal-proxies}).
 * In-memory: fine for the single-instance deployment; move to Redis if the API is scaled out.
 */
@Service
public class LoginAttemptService {

    private record Counter(int failures, Instant windowStart, Instant lockedUntil) {}

    private final Map<String, Counter> pairs = new ConcurrentHashMap<>();
    private final Map<String, Counter> accounts = new ConcurrentHashMap<>();
    private final Map<String, Counter> ips = new ConcurrentHashMap<>();
    private final int maxPerPair;
    private final int maxPerAccount;
    private final int maxPerIp;
    private final Duration lockFor;
    private Clock clock = Clock.systemUTC();

    public LoginAttemptService(@Value("${app.login.max-failures-per-account-ip:5}") int maxPerPair,
                               @Value("${app.login.max-failures-per-account:20}") int maxPerAccount,
                               @Value("${app.login.max-failures-per-ip:50}") int maxPerIp,
                               @Value("${app.login.lock-minutes:15}") long lockMinutes) {
        this.maxPerPair = maxPerPair;
        this.maxPerAccount = maxPerAccount;
        this.maxPerIp = maxPerIp;
        this.lockFor = Duration.ofMinutes(lockMinutes);
    }

    /** Throws 429 if this account (from this IP or everywhere) or this IP is currently locked. */
    public void checkAllowed(String username, String ip) {
        Instant now = clock.instant();
        check(pairs.get(pair(username, ip)), now, "Too many failed sign-in attempts. Try again in %d minute(s), or ask your admin to reset your password.");
        check(accounts.get(key(username)), now, "Too many failed sign-in attempts for this account. Try again in %d minute(s), or ask your admin to reset your password.");
        check(ips.get(ip), now, "Too many failed sign-in attempts from this network. Try again in %d minute(s).");
    }

    public void recordFailure(String username, String ip) {
        Instant now = clock.instant();
        bump(pairs, pair(username, ip), maxPerPair, now);
        bump(accounts, key(username), maxPerAccount, now);
        bump(ips, ip, maxPerIp, now);
    }

    public void recordSuccess(String username, String ip) {
        pairs.remove(pair(username, ip));
    }

    /**
     * A new password was set for the account (reset by an administrator, a new account, or changed by its owner):
     * wrong guesses at the old password no longer count against it, from any address. The per-IP counter stays,
     * because it guards every account.
     */
    public void forgetAccount(String username) {
        String k = key(username);
        if (k == null) return;
        accounts.remove(k);
        pairs.keySet().removeIf(p -> p.startsWith(k + "|"));
    }

    void useClock(Clock c) { this.clock = c; }

    private static String key(String username) {
        return username == null ? null : username.toLowerCase(Locale.ROOT);
    }

    private static String pair(String username, String ip) {
        return key(username) + "|" + ip;
    }

    private void check(Counter c, Instant now, String message) {
        if (c != null && c.lockedUntil() != null && now.isBefore(c.lockedUntil())) {
            long seconds = Math.max(1, Duration.between(now, c.lockedUntil()).getSeconds());
            throw new TooManyRequestsException(String.format(message, (seconds + 59) / 60), seconds);
        }
    }

    private void bump(Map<String, Counter> map, String key, int max, Instant now) {
        if (key == null) return;
        map.compute(key, (k, c) -> {
            if (c == null || now.isAfter(c.windowStart().plus(lockFor))) c = new Counter(0, now, null);
            int failures = c.failures() + 1;
            return new Counter(failures, c.windowStart(), failures >= max ? now.plus(lockFor) : c.lockedUntil());
        });
    }
}
