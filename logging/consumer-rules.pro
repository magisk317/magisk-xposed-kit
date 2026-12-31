# Crash logs and structured XLog records carry exception class names
# (javaClass.simpleName, stack-frame class names) in release builds.
# Keep the original names so R8 renaming cannot turn those values into opaque
# short names such as "u62" - the local crash-log reader greps frames by class name.
-keepnames class * extends java.lang.Throwable
