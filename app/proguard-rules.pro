# Keep our service and receiver classes
-keep class com.fivegguard.service.** { *; }
-keep class com.fivegguard.receiver.** { *; }

# Keep TelephonyCallback subclasses (reflection used by Android)
-keep class * extends android.telephony.TelephonyCallback { *; }

# Standard Android rules
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
