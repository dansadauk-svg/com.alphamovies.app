package com.alphamovies.app;

/** Plain Java regression checks, independent of Android instrumentation. */
public final class ViewingOnlyTest {
    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String base = AppConfig.WEBSITE_URL;
        check("AlphaMoviesAndroid/".equals(Distribution.AGENT), "Protected WordPress view");
        check(!AppRoute.allowRequest(base + "subscribe/", true), "No checkout POST");
        check(!AppRoute.allowRequest("https://checkout.flutterwave.com/pay", false), "No embedded checkout");
        for (String path : new String[]{"", "movies/", "the-movie/", "account/", "forgot-password/",
                "account/?redirect_to=https%253A%252F%252Falphamovies.com.ng%252Fthe-movie%252F",
                "wp-login.php?action=logout", "wp-admin/admin-ajax.php?action=mkmas_player_heartbeat",
                "wp-admin/admin-post.php?action=mkmas_login_user", "wp-json/mkpush/v2/register-token"}) {
            check(AppRoute.page(base + path), path);
        }
        for (String path : new String[]{"subscribe/", "Subscribe?plan=monthly", "redeem-code/", "checkout/",
                "account/?redirect_to=%252Fsubscribe%252F", "apk-download/", "payment-callback/",
                "wp-admin/", "admin-dashboard/", "?mkmas_payment=bank_transfer", "?mkvs_checkout=123",
                "?action=mkmas_start_paystack", "?mkmas_verify=1", "wp-admin/admin-post.php?action=mkmas_redeem_code",
                "?action=mkmas_submit_bank_receipt", "yadda-ake-biya-online-a-alpha-movies/",
                "wp-json/mkvs/v1/checkout", "subscribe/?download=1"}) {
            check(!AppRoute.page(base + path) && !AppRoute.download(base + path), path);
        }
        for (String url : new String[]{"https://alphamovies.com.ng.other.test/","https://alphamovies.com.ng@other.test/",
                "https://checkout.flutterwave.com/pay", "https://wa.me/123", "whatsapp://send", "intent://send",
                "https://paystack.com/pay/test.mp4", "http://alphamovies.com.ng/", "javascript:void(0)", "file:///sdcard/file"}) {
            check(!AppRoute.page(url) && !AppRoute.download(url) && !AppRoute.external(url), url);
        }
        check(AppRoute.download("https://cdn.example.org/a%20movie.mp4?signature=ab%2Fcd"), "Signed video");
        check(AppRoute.download("https://movies.r2.dev/object?X-Amz-Signature=abc"), "R2");
        check(AppRoute.download(base + "?action=mkmc_download_movie&id=2"), "Protected video");
        check(!AppRoute.movieAlert("Renew now", "Visit your account", base), "Renewal notification");
        check(!AppRoute.movieAlert("Updates", "Open", base + "subscribe/"), "Checkout notification");
        check(AppRoute.movieAlert("New movie", "Watch now", base + "movie/"), "Movie notification");
        System.out.println("Viewing-only route checks passed");
    }
}
