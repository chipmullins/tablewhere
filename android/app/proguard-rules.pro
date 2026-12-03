# The MapKit JS bridge is called from JavaScript by name.
-keepclassmembers class com.chipmullins.tablewhere.maps.** {
    @android.webkit.JavascriptInterface <methods>;
}
