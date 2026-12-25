# The engine is also a desktop library: key images (Crypter) use AWT, which Android does not have and the chat never calls
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
