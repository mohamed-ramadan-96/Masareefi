# FlowType is stored in Room by enum name (type.name / valueOf), so its
# constant names must survive minification or old data will not parse.
-keep class com.mohamedramadan.masareefi.domain.FlowType { *; }

# WorkManager instantiates workers by class name from its own database.
-keep class com.mohamedramadan.masareefi.backup.DriveBackupWorker { *; }
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
