# Keep the main Activity and config simple for WebView wrapper builds.
-keep class com.alphamovies.app.** { *; }

# The client and its inactive subscription implementation ship even when
# the release gate removes the entry point from the activity.
-keep class com.android.billingclient.api.** { *; }
-keep interface com.android.billingclient.api.** { *; }
