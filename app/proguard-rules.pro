# The engine is also a desktop library: key images (Crypter) use AWT, which Android does not have and the chat never calls
-dontwarn java.awt.**
-dontwarn javax.imageio.**
# The log of the phone can be read with a cable: nothing of the chat ends there
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); public static int w(...); public static int e(...); }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
