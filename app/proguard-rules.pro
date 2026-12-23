# Rely on pdfbox-android's bundled consumer-rules.pro instead of keeping every class.
# Explicitly allow R8 to skip excluded org.bouncycastle references in unsupported
# public-key PDF encryption handlers (PublicKeySecurityHandler / SecurityProvider).
-dontwarn org.bouncycastle.**
-dontwarn com.tom_roush.pdfbox.pdmodel.encryption.PublicKeySecurityHandler
-dontwarn com.tom_roush.pdfbox.pdmodel.encryption.SecurityProvider
-dontwarn javax.xml.xpath.**
# Optional JP2Android dependency referenced only by PdfBox JPXFilter (not used for rendering)
-dontwarn com.gemalto.jp2.**
