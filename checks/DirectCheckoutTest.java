package com.alphamovies.app;

public final class DirectCheckoutTest {
    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String base = AppConfig.WEBSITE_URL;
        check(AppRoute.frame("https://challenges.cloudflare.com/turnstile/"), "Verification frame");
        check(!AppRoute.frame("https://challenges.cloudflare.com.invalid/"), "Lookalike frame");
        check("AlphaMoviesDirectAndroid/".equals(Distribution.AGENT), "Standalone WordPress view");
        for (String path : new String[]{"subscribe/", "redeem-code/", "?mkmas_payment=bank_transfer",
                "wp-admin/admin-post.php?action=mkmas_redeem_code", "wp-json/mkvs/v1/checkout",
                "wp-admin/admin-ajax.php?action=mkvs_pay", "payment-callback/?tx_ref=123"}) {
            String url = base + path;
            check(AppRoute.page(url) && AppRoute.allowRequest(url, true), path);
            check(!AppRoute.download(url) && !AppRoute.external(url) && !AppRoute.launch(url), path);
        }
        for (String url : new String[]{"https://wa.me/123?text=I%20have%20paid",
                "https://checkout.flutterwave.com/pay/order", "https://checkout.paystack.com/pay"}) {
            check(AppRoute.external(url) && !AppRoute.allowRequest(url, true) && !AppRoute.download(url), url);
        }
        check(AppRoute.gateway("https://checkout.flutterwave.com/order"), "Flutterwave");
        check(!AppRoute.gateway("https://flutterwave.com.untrusted.test/pay"), "Untrusted gateway");
        for (String url : new String[]{"https://alphamovies.com.ng@bad.test/", "javascript:alert(1)",
                "intent://payment", "file:///sdcard", "http://alphamovies.com.ng/subscribe/"}) {
            check(!AppRoute.external(url) && !AppRoute.page(url) && !AppRoute.download(url), url);
        }
        check(AppRoute.launch(base + "example-movie/"), "Notification destination");
        check(AppRoute.download("https://cdn.example.org/film.mp4?sig=1"), "Signed video");
        System.out.println("Direct checkout, handoff and download checks passed");
    }
}
