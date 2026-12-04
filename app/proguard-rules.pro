# Eigener App-Code bleibt vollständig erhalten (Serialisierung, WorkManager, Reflexion) –
# R8 verkleinert vor allem die großen Bibliotheken (Compose, Icons).
-keep class io.github.ridgebackattack.oakpass.** { *; }

# Lesbare Stacktraces
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile
