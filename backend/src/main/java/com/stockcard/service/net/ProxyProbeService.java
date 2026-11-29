package com.stockcard.service.net;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.springframework.stereotype.Service;

/** Tries every data source directly and through a proxy, so the user can see which ones need the proxy. */
@Service
public class ProxyProbeService {

    public enum Recommendation {
        DIRECT,
        PROXY,
        UNREACHABLE
    }

    /** {@code status} is the HTTP code (0 when no response); {@code error} a short reason when there was none. */
    public record Attempt(boolean ok, int status, String error, long millis) {}

    public record Result(String id, String label, Attempt direct, Attempt proxy, Recommendation recommendation) {}

    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0 Safari/537.36 stock-card/1.0";

    /** Probes all sources in parallel; {@code address} (host:port) may be blank, then only the direct column is filled. */
    public List<Result> probe(String address) {
        Proxy proxy = ProxySettingsService.toProxy(ProxySettingsService.normalizeAddress(address));
        ProxyTarget[] targets = ProxyTarget.values();
        ExecutorService pool = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "proxy-probe");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<Attempt>> direct = new ArrayList<>();
            List<Future<Attempt>> proxied = new ArrayList<>();
            for (ProxyTarget t : targets) {
                direct.add(pool.submit(() -> attempt(t, Proxy.NO_PROXY)));
                proxied.add(proxy == null ? null : pool.submit(() -> attempt(t, proxy)));
            }
            List<Result> out = new ArrayList<>();
            for (int i = 0; i < targets.length; i++) {
                Attempt d = get(direct.get(i));
                Attempt p = proxied.get(i) == null ? null : get(proxied.get(i));
                out.add(new Result(targets[i].name(), targets[i].label(), d, p, recommend(d, p)));
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    static Recommendation recommend(Attempt direct, Attempt proxy) {
        if (direct.ok()) return Recommendation.DIRECT;
        if (proxy != null && proxy.ok()) return Recommendation.PROXY;
        return Recommendation.UNREACHABLE;
    }

    /**
     * Reachable = the server answered and did not refuse us: 2xx / 3xx, or 400 / 401 / 404 / 405 (the probe URL lacks a key or
     * the exact path, but the host clearly works). 403 / 429 / 451 and 5xx count as blocked.
     */
    static boolean reachable(int status) {
        return (status >= 200 && status < 400) || status == 400 || status == 401 || status == 404 || status == 405;
    }

    private static Attempt attempt(ProxyTarget target, Proxy proxy) {
        long start = System.nanoTime();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(target.probeUrl()).toURL().openConnection(proxy);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty(
                    "User-Agent", target.probeUserAgent() != null ? target.probeUserAgent() : USER_AGENT);
            conn.setRequestProperty("Accept", "*/*");
            int status = conn.getResponseCode();
            return new Attempt(reachable(status), status, reachable(status) ? null : "HTTP " + status, elapsed(start));
        } catch (IOException | RuntimeException e) {
            return new Attempt(false, 0, describe(e), elapsed(start));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String describe(Exception e) {
        String type = e.getClass().getSimpleName();
        String msg = e.getMessage() == null ? "" : e.getMessage();
        String text = switch (type) {
            case "SocketTimeoutException" -> "超时";
            case "ConnectException" -> "连接被拒绝或无法连接";
            case "UnknownHostException" -> "域名无法解析";
            case "SSLHandshakeException", "SSLException" -> "TLS 握手失败";
            default -> type;
        };
        return msg.isBlank() ? text : text + "：" + (msg.length() > 120 ? msg.substring(0, 120) + "…" : msg);
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    private static Attempt get(Future<Attempt> f) {
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt(false, 0, "已中断", 0);
        } catch (ExecutionException e) {
            return new Attempt(false, 0, String.valueOf(e.getCause()), 0);
        }
    }
}
