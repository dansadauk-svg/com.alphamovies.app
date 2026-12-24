package com.alphamovies.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.ProductDetails.PricingPhase;
import com.android.billingclient.api.ProductDetails.SubscriptionOfferDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

final class AlphaPlayBilling {
    private static final String PRODUCT = "alpha_movies_premium";
    private static final int OK = BillingClient.BillingResponseCode.OK;
    private static final int INK = Color.rgb(20, 20, 32);
    private static final int ACCENT = Color.rgb(192, 36, 18);
    private static final String UNAVAILABLE = "Google Play is not available. Check your connection and Google Play account, then try again.";
    private final Activity activity;
    private final Runnable showAccount;
    private final BillingClient client;
    private final PlayApi api = new PlayApi();
    private boolean connecting, closed, busy, visible, awaitingResult;
    private long lastVerified;
    private String lastToken = "";
    private AlertDialog dialog;
    private Runnable onReady;

    static boolean enabledInBuild() {
        return BuildConfig.PLAY_BILLING_ENABLED && Distribution.VIEWING_ONLY;
    }

    // No BillingClient, session, Play connection or background restore when disabled.
    static AlphaPlayBilling createIfEnabled(Activity activity, Runnable showAccount) {
        return enabledInBuild() ? new AlphaPlayBilling(activity, showAccount) : null;
    }

    private AlphaPlayBilling(Activity activity, Runnable showAccount) {
        this.activity = activity;
        this.showAccount = showAccount;
        client = BillingClient.newBuilder(activity)
                .setListener((result, purchases) -> ui(() -> purchaseUpdate(result, purchases)))
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .enableAutoServiceReconnection().build();
    }

    private void ui(Runnable action) {
        activity.runOnUiThread(() -> {
            if (!closed && !activity.isFinishing() && !activity.isDestroyed()) action.run();
        });
    }

    void close() {
        closed = true;
        onReady = null;
        if (dialog != null) dialog.dismiss();
        api.close();
        client.endConnection();
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }

    private void finish(String message) {
        busy = false;
        if (visible && message != null) toast(message);
        visible = false;
    }

    private void error(String reason) {
        if ("login".equals(reason) || "session".equals(reason)) {
            if (visible) showAccount.run();
            finish("Sign in to Alpha Movies first, then open your subscription again.");
        } else if ("wrong_account".equals(reason)) {
            finish("Sign in with the Alpha Movies account that made this purchase.");
        } else if ("tester_only".equals(reason)) {
            finish("This Alpha Movies account is not on the license tester list.");
        } else {
            finish("Could not verify your account. If you already paid, use Restore purchases. Do not pay again.");
        }
    }

    private void connect(Runnable work) {
        if (client.isReady()) { work.run(); return; }
        onReady = work;
        if (connecting) return;
        connecting = true;
        client.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult result) {
                ui(() -> {
                    connecting = false;
                    Runnable next = onReady;
                    onReady = null;
                    if (next == null) return;
                    if (result.getResponseCode() == OK) next.run();
                    else finish(UNAVAILABLE);
                });
            }
            @Override public void onBillingServiceDisconnected() {
                ui(() -> {
                    if (connecting) {
                        connecting = false;
                        onReady = null;
                        finish(UNAVAILABLE);
                    }
                });
            }
        });
    }

    void open(String action) {
        if (closed || !enabledInBuild()) return;
        if ("manage".equals(action)) { manage(); return; }
        if (busy || awaitingResult) {
            toast("Checking Google Play. Please try again in a moment.");
            return;
        }
        if (dialog != null && dialog.isShowing()) return;
        busy = true;
        visible = true;
        if ("restore".equals(action)) {
            toast("Checking your Google Play purchases…");
            connect(this::queryOwned);
        } else {
            toast("Checking your membership…");
            api.session((info, failure) -> {
                if (failure != null) { error(failure); return; }
                if (!canBuy(info)) { status(info); return; }
                connect(() -> queryPlans(info));
            });
        }
    }

    private boolean canBuy(JSONObject info) {
        return enabledInBuild() && info.optBoolean("enabled") && "google_play".equals(info.optString("mode"))
                && PRODUCT.equals(info.optString("product")) && !info.optBoolean("active") &&
                !info.optBoolean("blocked") && !info.optBoolean("play");
    }

    private void status(JSONObject info) {
        String message = info.optBoolean("active")
                ? "Membership active. You do not need to make another payment."
                : "New subscriptions are unavailable. You can restore existing Google Play purchases.";
        finish(null);
        dialog = new AlertDialog.Builder(activity).setTitle("Alpha Movies Premium").setMessage(message)
                .setPositiveButton("Manage in Play", (d, which) -> manage())
                .setNeutralButton("Restore", (d, which) -> activity.getWindow().getDecorView().post(() -> open("restore")))
                .setNegativeButton("Close", null).show();
    }

    private boolean allowed(JSONObject session, String id) {
        org.json.JSONArray plans = session.optJSONArray("plans");
        if (plans == null) return false;
        for (int i = 0; i < plans.length(); ++i) {
            if (id.equals(plans.optString(i))) return true;
        }
        return false;
    }

    private void queryPlans(JSONObject session) {
        QueryProductDetailsParams.Product product = QueryProductDetailsParams.Product.newBuilder()
                .setProductId(PRODUCT).setProductType(BillingClient.ProductType.SUBS).build();
        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(Collections.singletonList(product)).build();
        client.queryProductDetailsAsync(params, (result, details) -> ui(() -> {
            if (result.getResponseCode() != OK) { finish(UNAVAILABLE); return; }
            for (ProductDetails item : details.getProductDetailsList()) {
                if (PRODUCT.equals(item.getProductId()) && item.getSubscriptionOfferDetails() != null) {
                    showOffers(session, item, item.getSubscriptionOfferDetails());
                    return;
                }
            }
            finish("There are no plans for this Google Play account or region yet.");
        }));
    }

    private String terms(SubscriptionOfferDetails offer) {
        if (offer.getInstallmentPlanDetails() != null || offer.getTransitionPlanDetails() != null ||
                offer.getOfferToken().isEmpty()) return null;
        List<PricingPhase> phases = offer.getPricingPhases().getPricingPhaseList();
        if (phases.isEmpty()) return null;
        PricingPhase regular = phases.get(phases.size() - 1);
        String label = PlanText.label(offer.getBasePlanId(), regular.getBillingPeriod());
        if (label == null || regular.getPriceAmountMicros() <= 0 ||
                regular.getRecurrenceMode() != ProductDetails.RecurrenceMode.INFINITE_RECURRING) return null;
        StringBuilder result = new StringBuilder(label);
        if (offer.getOfferId() != null) {
            if (!offer.getOfferTags().contains("alpha-promo")) return null;
            result.append("  ·  Special offer");
        }
        for (int i = 0; i < phases.size(); i++) {
            PricingPhase phase = phases.get(i);
            boolean last = i == phases.size() - 1;
            String rate = PlanText.describe(phase.getBillingPeriod(), phase.getBillingCycleCount(),
                    phase.getPriceAmountMicros() == 0 ? "Free" : phase.getFormattedPrice(), last);
            if (rate == null) return null;
            result.append(i == 0 ? "\n" : ", then ").append(rate);
        }
        return result.toString();
    }

    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }

    private void text(LinearLayout panel, String label, int size, boolean bold, int color) {
        TextView line = new TextView(activity);
        line.setText(label);
        line.setTextSize(size);
        line.setTextColor(color);
        line.setPadding(0, dp(3), 0, dp(6));
        if (bold) line.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(line);
    }

    private void showOffers(JSONObject session, ProductDetails item, List<SubscriptionOfferDetails> offers) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(20), dp(20), dp(12));
        panel.setBackgroundColor(Color.WHITE);
        scroll.addView(panel);
        text(panel, "ALPHA MOVIES   /   PREMIUM", 13, true, ACCENT);
        text(panel, "Choose a plan", 25, true, INK);
        text(panel, "Watch and download premium movies. Google Play charges your selected plan automatically each period until you cancel in Google Play.", 15, false, INK);
        int count = 0;
        for (String id : PlanText.IDS) {
            for (SubscriptionOfferDetails offer : offers) {
                if (!allowed(session, id) || !id.equals(offer.getBasePlanId())) continue;
                String description = terms(offer);
                if (description == null) continue;
                Button row = new Button(activity);
                row.setAllCaps(false);
                row.setText(description);
                row.setTextSize(16);
                row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                row.setTextColor(Color.WHITE);
                row.setPadding(dp(16), dp(13), dp(16), dp(13));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(ACCENT);
                bg.setCornerRadius(dp(12));
                row.setBackground(bg);
                row.setOnClickListener(v -> {
                    if (busy || awaitingResult) return;
                    dialog.dismiss();
                    purchase(session.optString("account"), item, offer);
                });
                LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
                layout.topMargin = dp(9);
                panel.addView(row, layout);
                count++;
            }
        }
        if (count == 0) { finish("No eligible auto-renewing plans are available."); return; }
        text(panel, "Review and confirm payment in Google Play. Manage or cancel from Account.", 13, false, INK);
        finish(null);
        dialog = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setView(scroll).setNegativeButton("Close", null)
                .setNeutralButton("Restore purchases", (d, which) ->
                        scroll.post(() -> open("restore"))).show();
    }

    private void purchase(String account, ProductDetails product, SubscriptionOfferDetails offer) {
        busy = true;
        visible = true;
        api.session((fresh, failure) -> {
            if (failure != null) { error(failure); return; }
            if (!canBuy(fresh) || !allowed(fresh, offer.getBasePlanId())) { status(fresh); return; }
            if (!account.equals(fresh.optString("account"))) { error("wrong_account"); return; }
            if (!client.isReady() || !activity.hasWindowFocus()) {
                finish("Open plans again to review this purchase.");
                return;
            }
            BillingFlowParams.ProductDetailsParams line = BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(product).setOfferToken(offer.getOfferToken()).build();
            BillingFlowParams flow = BillingFlowParams.newBuilder().setObfuscatedAccountId(account)
                    .setProductDetailsParamsList(Collections.singletonList(line)).build();
            awaitingResult = true;
            busy = false;
            BillingResult launch = client.launchBillingFlow(activity, flow);
            if (launch.getResponseCode() != OK && awaitingResult) purchaseUpdate(launch, null);
        });
    }

    void resume() {
        if (!enabledInBuild() || closed || busy || (dialog != null && dialog.isShowing())) return;
        if (awaitingResult) {
            // Recover a result if Play returned without delivering the callback.
            activity.getWindow().getDecorView().postDelayed(() -> {
                if (closed || busy || !awaitingResult || !activity.hasWindowFocus()) return;
                awaitingResult = false;
                visible = true;
                busy = true;
                connect(this::queryOwned);
            }, 1800);
            return;
        }
        visible = false;
        busy = true;
        connect(this::queryOwned);
    }

    private void queryOwned() {
        QueryPurchasesParams params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS).build();
        client.queryPurchasesAsync(params, (result, purchases) -> ui(() -> {
            if (result.getResponseCode() != OK) { finish(UNAVAILABLE); return; }
            handleOwned(purchases);
        }));
    }

    private void purchaseUpdate(BillingResult result, List<Purchase> purchases) {
        boolean manual = awaitingResult;
        awaitingResult = false;
        visible = visible || manual;
        int code = result.getResponseCode();
        if (code == BillingClient.BillingResponseCode.USER_CANCELED) { finish("Purchase cancelled."); return; }
        if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            busy = true;
            connect(this::queryOwned);
        } else if (code == OK && purchases != null) {
            busy = true;
            handleOwned(purchases);
        } else finish(UNAVAILABLE);
    }

    private void handleOwned(List<Purchase> purchases) {
        Purchase newest = null;
        boolean pending = false;
        for (Purchase purchase : purchases) {
            List<Purchase.Product> products = purchase.getProductsList();
            if (products.size() != 1 || !PRODUCT.equals(products.get(0).getProductId())) continue;
            if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) pending = true;
            if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED &&
                    (newest == null || purchase.getPurchaseTime() > newest.getPurchaseTime())) newest = purchase;
        }
        if (newest == null) {
            finish(pending ? "Payment pending. Access starts once Google Play confirms payment."
                    : "No Alpha Movies purchase found on this Google Play account.");
            return;
        }
        String token = newest.getPurchaseToken();
        if (!visible && token.equals(lastToken) && SystemClock.elapsedRealtime() - lastVerified < 300000) {
            finish(null);
            return;
        }
        if (visible) toast("Verifying your purchase with Google Play…");
        api.session((info, failure) -> {
            if (failure != null) { error(failure); return; }
            api.verify(info.optString("nonce"), token, (data, issue) -> {
                if (issue != null) { error(issue); return; }
                String result = data.optString("result");
                if ("active".equals(result)) {
                    lastToken = token;
                    lastVerified = SystemClock.elapsedRealtime();
                    if (visible) showAccount.run();
                    finish("Alpha Movies Premium is active.");
                } else if ("syncing".equals(result)) {
                    if (visible) showAccount.run();
                    finish("Your access is active. Confirmation is still syncing. Do not pay again.");
                } else if ("pending".equals(result)) {
                    finish("Your payment is pending in Google Play.");
                } else finish("This purchase is not active. Check your subscription in Google Play.");
            });
        });
    }

    private void manage() {
        Uri page = Uri.parse("https://play.google.com/store/account/subscriptions").buildUpon()
                .appendQueryParameter("sku", PRODUCT).appendQueryParameter("package", activity.getPackageName()).build();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, page).setPackage("com.android.vending"));
        } catch (android.content.ActivityNotFoundException missing) {
            try { activity.startActivity(new Intent(Intent.ACTION_VIEW, page)); }
            catch (android.content.ActivityNotFoundException ignored) {
                toast("Open Google Play, then Payments & subscriptions → Subscriptions.");
            }
        }
    }
}
