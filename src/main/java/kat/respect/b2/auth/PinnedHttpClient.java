package kat.respect.b2.auth;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Base64;

/**
 * HTTP client that pins the auth server's TLS public key (SPKI). Normal
 * certificate-chain validation still runs; on top of it the leaf's SPKI
 * SHA-256 must equal the pin baked into {@link AuthConstants}. When no pin is
 * configured (dev builds) plain validation applies.
 */
public final class PinnedHttpClient {

    private static final HttpClient CLIENT = build();

    private static HttpClient build() {
        try {
            String pin = AuthConfig.getSpkiPin();
            HttpClient.Builder builder = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL);
            if (pin == null || pin.isBlank()) {
                return builder.build();
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            TrustManager[] managers = new TrustManager[tmf.getTrustManagers().length];
            for (int i = 0; i < managers.length; i++) {
                if (tmf.getTrustManagers()[i] instanceof X509ExtendedTrustManager base) {
                    managers[i] = new PinningManager(base, pin);
                } else {
                    managers[i] = tmf.getTrustManagers()[i];
                }
            }
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, managers, new java.security.SecureRandom());
            return builder.sslContext(ctx).build();
        } catch (Exception e) {
            throw new IllegalStateException("failed to build pinned client", e);
        }
    }

    private static final class PinningManager extends X509ExtendedTrustManager {
        private final X509ExtendedTrustManager delegate;
        private final String pin;

        PinningManager(X509ExtendedTrustManager delegate, String pin) {
            this.delegate = delegate;
            this.pin = pin;
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            delegate.checkServerTrusted(chain, authType);
            checkPin(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
            delegate.checkServerTrusted(chain, authType, socket);
            checkPin(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
            delegate.checkServerTrusted(chain, authType, engine);
            checkPin(chain);
        }

        /**
         * The pin may match ANY cert in the chain. Pinning the intermediate
         * (e.g. Cloudflare's WE1) survives leaf-certificate rotations, which
         * pinning only the leaf would break every few months.
         */
        private void checkPin(X509Certificate[] chain) throws CertificateException {
            if (chain.length == 0) throw new CertificateException("empty chain");
            for (X509Certificate cert : chain) {
                if (spkiSha256(cert).equalsIgnoreCase(pin)) return;
            }
            throw new CertificateException("SPKI pin mismatch");
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            delegate.checkClientTrusted(chain, authType);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
            delegate.checkClientTrusted(chain, authType, socket);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
            delegate.checkClientTrusted(chain, authType, engine);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return delegate.getAcceptedIssuers();
        }
    }

    public static String spkiSha256(X509Certificate cert) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(cert.getPublicKey().getEncoded());
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static HttpResponse<String> post(String path, String json, String bearer) throws Exception {
        return post(path, json, bearer, Duration.ofSeconds(8));
    }

    /**
     * POST with a per-request timeout. The heartbeat uses a short one so a dead
     * tunnel/dns fails fast instead of pinning the thread for the full 15s.
     * The request timeout covers connect + TLS + response, so this bounds the
     * whole exchange even though the shared client's connectTimeout is 10s.
     */
    public static HttpResponse<String> post(String path, String json, String bearer, Duration timeout) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(AuthConfig.getServerUrl() + path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("User-Agent", "respect-client/2");
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        return CLIENT.send(b.POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    public static HttpResponse<String> get(String path, String bearer) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(AuthConfig.getServerUrl() + path))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "respect-client/2");
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        return CLIENT.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private PinnedHttpClient() {
    }
}
