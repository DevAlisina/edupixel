import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeSystemProperties;

/**
 * The Windows native library publishes mDNS over IPv4 only. Register the
 * property in the image's runtime defaults, before the JDK initializes Net.
 * A build-time -D or a property set in edupixel_start is not sufficient.
 */
public final class WindowsNetworkFeature implements Feature {
    @Override
    public void beforeAnalysis(BeforeAnalysisAccess access) {
        RuntimeSystemProperties.register("java.net.preferIPv4Stack", "true");
    }
}
