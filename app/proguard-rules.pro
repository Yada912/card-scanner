-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep kotlinx.serialization generated serializers and serializable models under R8 full mode
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keepclasseswithmembers class io.github.yada912.cardscanner.model.** {
    *** Companion;
}
-keepclassmembers class io.github.yada912.cardscanner.model.** {
    *** $serializer;
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keep,includedescriptorclasses class io.github.yada912.cardscanner.model.**$$serializer { *; }
-keepclasseswithmembers class io.github.yada912.cardscanner.ui.config.** {
    *** Companion;
}
-keepclassmembers class io.github.yada912.cardscanner.ui.config.** {
    *** $serializer;
}
-keep,includedescriptorclasses class io.github.yada912.cardscanner.ui.config.**$$serializer { *; }

# Keep Android entrypoints
-keep class io.github.yada912.cardscanner.system.hce.CardScannerHceService { *; }
-keep class io.github.yada912.cardscanner.MainActivity { *; }
-keep class io.github.yada912.cardscanner.CardScannerApplication { *; }
