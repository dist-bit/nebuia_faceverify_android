# JNI: el detector nativo busca estas clases y métodos por nombre.
-keep class com.distbit.faceverify.internal.NativeFaceDetector { *; }
-keep class com.distbit.faceverify.** implements android.os.Parcelable { *; }
