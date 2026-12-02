import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

final class StudentPhoto {
    private StudentPhoto() {}

    private static Path DIRECTORY = Path.of("data", "student-photos");

    static void configure(Path directory) { DIRECTORY = directory.resolve("data/student-photos"); }

    static String url(long studentId) {
        return "/api/students/" + studentId + "/photo";
    }

    static Path path(long studentId) {
        return DIRECTORY.resolve(studentId + ".jpg");
    }

    static void write(long studentId, byte[] jpeg) throws IOException {
        write(path(studentId), jpeg);
    }

    static void write(Path target, byte[] jpeg) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
        try {
            Files.write(temporary, jpeg);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static byte[] normalize(byte[] upload) throws IOException {
        return normalize(upload, 1200);
    }

    static byte[] normalize(byte[] upload, int maxSize) throws IOException {
        BufferedImage image;
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(upload))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidPhoto();
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) throw invalidPhoto();
                reader.setInput(input, true, true);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > 12_000_000) {
                    throw new IllegalArgumentException("ابعاد عکس نباید بیشتر از ۱۲ مگاپیکسل باشد");
                }
                image = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw invalidPhoto();
        }

        double scale = Math.min(1.0, (double) maxSize / Math.max(image.getWidth(), image.getHeight()));
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        var rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = rgb.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(image, 0, 0, width, height, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(rgb, "jpeg", output);
        return output.toByteArray();
    }

    private static IllegalArgumentException invalidPhoto() {
        return new IllegalArgumentException("یک عکس معتبر JPG یا PNG انتخاب کنید");
    }
}
