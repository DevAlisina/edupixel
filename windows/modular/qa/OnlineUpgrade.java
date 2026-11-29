import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;

public final class OnlineUpgrade {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected disposable installation root");
        Updater updater = new Updater(Path.of(args[0]));
        try (FileChannel channel = updater.openSession(); FileLock lock = Updater.acquireSession(channel)) {
            Updater.Manifest old = updater.current();
            try (Updater.Source source = updater.online(old.arch())) {
                if (!source.network()) throw new IllegalStateException("Expected online source");
                Updater.Observer observer = progress -> {};
                Updater.Plan plan = updater.plan(source, observer);
                if (plan.download() <= 0) throw new IllegalStateException("No changed modules to download");
                System.out.println("Online planned module bytes: " + plan.download());
                System.out.println("Online target sequence: " + plan.next().sequence());
                System.out.println("Online target manifest: " + Updater.digest(plan.next().bytes()));
                updater.apply(source, plan, observer);
            }
        }
    }
}
