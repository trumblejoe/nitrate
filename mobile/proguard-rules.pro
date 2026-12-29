# Jellyfin SDK models are serialized with kotlinx.serialization.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-dontwarn org.slf4j.**
# R8 (9.5.29 and 9.5.39) takes this channel's trySend to be given only Unit, which other channels are, and writes code
# Android refuses (VerifyError): no UDP socket opened, so no servers or receivers were found on the network, and nothing
# said why. Left as written, R8 may still rename it or leave it out (tools/verify-apps.sh checks both apps' code).
-keep,allowobfuscation,allowshrinking class io.ktor.network.sockets.DatagramSendChannel { *; }
