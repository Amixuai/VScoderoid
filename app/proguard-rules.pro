# commons-compress and xz are used by the rootfs unpacker; optional codecs they reference are not shipped.
-dontwarn **
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
