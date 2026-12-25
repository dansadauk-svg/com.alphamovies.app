package com.alphamovies.app;

import java.net.URI;
import java.net.URLDecoder;
import java.util.regex.Pattern;

/** Separate standalone web checkout from the protected Play viewing routes. */
final class AppRoute {
    private static final String SITE = URI.create(AppConfig.WEBSITE_URL).getHost();
    private static final Pattern PURCHASE = Pattern.compile(
            "(?:^|/)(?:subscribe|subscription[s]?|renew|plans|pricing|buy|pay|payments?|payment-callback|"
            + "bank-transfer|checkout|paystack|flutterwave|redeem-code|activate-code|apk-download|admin-dashboard|"
            + "mkvs(?:[-/]payments?)?|yadda-ake-biya[^/?#]*)(?:[/?#;&]|$)"
            + "|(?:[?&#;])(?:mkmas_(?:payment|paystack_callback|verify|code|plan)|mkvs_[a-z_]+|mkplay|"
            + "transaction_id|trxref|tx_ref|payment_link|payment_method)="
            + "|[?&#;]action=(?:mkmas_(?:start_|redeem_|.*?paystack|.*?bank_)|mkvs_|mkfma_)"
            + "|/wp-admin(?:/|$)(?!admin-(?:ajax|post)\\.php(?:[?#]|$))"
            + "|(?:^|[/.])(?:paystack\\.(?:co|com)|paystack\\.shop|flutterwave\\.com|paydsd\\.[a-z.]+|"
            + "wa\\.me|whatsapp\\.com|t\\.me|checkout\\.flutterwave\\.com)(?:[/:?#]|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO = Pattern.compile("\\.(?:mp4|mkv|avi|mov|webm|m4v|3gp)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOWNLOAD = Pattern.compile(
            "(?:[?&](?:mk_download_link|mkmc_download_movie|download|response-content-disposition)=|"
            + "[?&]action=mkmc_download_movie(?:&|$)|/download(?:-movie)?(?:[/?]|$))", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROMOTION = Pattern.compile(
            "subscribe|subscription|\\brenew(?:al)?\\b|payment|paystack|flutterwave|bank transfer|whatsapp|"
            + "wa\\.me|\\bpay now\\b|\\bbiya\\b|\\bsaye\\b|\\baccount number\\b|https?://|₦", Pattern.CASE_INSENSITIVE);

    private AppRoute() {}

    private static URI parse(String url) {
        if (url == null || url.indexOf('\\') >= 0) return null;
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) return null;
            return uri;
        } catch (Exception ignored) { return null; }
    }

    static boolean site(String url) {
        URI uri = parse(url);
        return uri != null && (SITE.equalsIgnoreCase(uri.getHost()) || ("www." + SITE).equalsIgnoreCase(uri.getHost()));
    }

    // Login return URLs can be nested and percent-encoded more than once.
    static boolean blocked(String url) {
        if (url == null) return true;
        try {
            for (int i = 0; i < 4; i++) {
                if (PURCHASE.matcher(url).find() || url.indexOf('\\') >= 0) return true;
                if (url.indexOf('%') < 0) return false;
                url = URLDecoder.decode(url.replaceAll("%(?![a-fA-F0-9]{2})", "%25"), "UTF-8");
            }
            return PURCHASE.matcher(url).find() || url.matches(".*%[0-9a-fA-F]{2}.*");
        } catch (Exception ignored) { return true; }
    }

    static boolean page(String url) {
        return Distribution.VIEWING_ONLY ? site(url) && !blocked(url)
                : parse(url) != null && !external(url);
    }

    // Notifications and outside intents cannot start a payment or a callback.
    static boolean launch(String url) {
        return site(url) && !blocked(url);
    }

    static boolean gateway(String url) {
        if (Distribution.VIEWING_ONLY) return false;
        URI uri = parse(url);
        if (uri == null) return false;
        String host = uri.getHost().toLowerCase(java.util.Locale.ROOT);
        return host.equals("flutterwave.com") || host.endsWith(".flutterwave.com")
                || host.equals("paystack.com") || host.endsWith(".paystack.com")
                || host.equals("paystack.co") || host.endsWith(".paystack.co");
    }

    // Payment providers stay inside WebView with the same cookie session.
    // Messaging links are handed to Android so the customer can attach a receipt.
    static boolean external(String url) {
        if (Distribution.VIEWING_ONLY || url == null) return false;
        URI uri = parse(url);
        if (uri == null) {
            try {
                uri = new URI(url);
                return "whatsapp".equalsIgnoreCase(uri.getScheme()) && "send".equalsIgnoreCase(uri.getHost());
            } catch (Exception ignored) { return false; }
        }
        String host = uri.getHost().toLowerCase(java.util.Locale.ROOT);
        return host.equals("wa.me") || host.equals("whatsapp.com") || host.endsWith(".whatsapp.com")
                || host.equals("t.me");
    }

    static boolean allowRequest(String url, boolean mainFrame) {
        if (mainFrame) return page(url);
        return !Distribution.VIEWING_ONLY || !blocked(url);
    }

    static boolean frame(String url) {
        if (page(url) || gateway(url) || "about:blank".equals(url)) return true;
        URI uri = parse(url);
        return !Distribution.VIEWING_ONLY && uri != null
                && "challenges.cloudflare.com".equalsIgnoreCase(uri.getHost());
    }

    static boolean download(String url) {
        URI uri = parse(url);
        if (uri == null || blocked(url)) return false;
        String host = uri.getHost().toLowerCase(java.util.Locale.ROOT);
        return VIDEO.matcher(uri.getPath()).find()
                || (site(url) && DOWNLOAD.matcher(url).find())
                || host.endsWith(".r2.dev") || host.endsWith(".r2.cloudflarestorage.com");
    }

    static boolean movieAlert(String title, String body, String url) {
        return (url == null || url.trim().isEmpty() || launch(url.trim()))
                && !PROMOTION.matcher(title + " " + body).find();
    }
}
