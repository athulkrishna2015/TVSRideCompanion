# R8 keep rules for minified release builds.
#
# osmdroid instantiates some tile-provider / view helpers reflectively and
# references optional SLF4J/Apache classes that are not on the Android runtime
# classpath.
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
