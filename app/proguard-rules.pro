# Storm's own code is small: keep it whole so reflection-based pieces (WorkManager workers, Room, receivers)
# never break. Libraries (Compose, OkHttp, kotlinx) are still shrunk and optimised with their own consumer rules.
-keep class app.storm.** { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
