package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

/** 只处理专题返回的同花顺静态图。图片下载不携带行情密钥，不占用行情查询的线程池。 */
final class TopicImages {
    private static final Pattern COVER = Pattern.compile(
            "https?://u[.]thsi[.]cn/imgsrc/news/([a-zA-Z0-9_-]{1,128}[.](?:jpe?g|png|webp))");
    private static final int MAX_BYTES = 3 * 1024 * 1024;
    private final Cache<String, String> sources = Caffeine.newBuilder()
            .maximumSize(2000).expireAfterWrite(Duration.ofDays(1)).build();
    private final Cache<String, byte[]> images = Caffeine.newBuilder()
            .maximumWeight(24 * 1024 * 1024).weigher((String key, byte[] bytes) -> bytes.length)
            .expireAfterWrite(Duration.ofHours(12)).build();
    private final Semaphore slots = new Semaphore(4);

    // 列表解析时登记可信来源。缩略图接口只接受已登记的文件名，不能由调用方指定下载地址。
    String register(String url) {
        var match = COVER.matcher(url);
        if (!match.matches()) return "";
        String https = url.replace("http:", "https:");
        sources.put(match.group(1), https);
        return https;
    }

    byte[] get(String file, boolean featured) {
        String url = sources.getIfPresent(file);
        if (url == null || file.endsWith(".webp")) return null;
        // 同一封面可同时出现在主栏和侧栏，缓存键必须区分宽度。
        int width = featured ? 1080 : 360;
        return images.get(width + "/" + file, key -> {
            try {
                if (!slots.tryAcquire(2, java.util.concurrent.TimeUnit.SECONDS)) return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            try {
                return resize(download(url), width);
            } catch (IOException | IllegalArgumentException e) {
                // 前端可继续使用列表里的原图，失败结果不写入缓存。
                return null;
            } finally {
                slots.release();
            }
        });
    }

    private static byte[] download(String url) throws IOException {
        var connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        // 仅允许访问登记时校验过的地址，禁止跟随跳转到其他主机。
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(2000);
        connection.setReadTimeout(3000);
        try {
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > MAX_BYTES)
                throw new IOException("封面不可用");
            try (var stream = connection.getInputStream()) {
                // 分块传输可能没有 Content-Length，多读一个字节才能区分恰好达到上限与超限。
                byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IOException("封面过大");
                return bytes;
            }
        } finally {
            connection.disconnect();
        }
    }

    static byte[] resize(byte[] bytes, int width) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(input);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if ((long) w * h > 16_000_000 || h > w * 2L) return null;
                // 解码时先降采样，避免为缩略图创建全分辨率位图。
                var param = reader.getDefaultReadParam();
                int step = Math.max(1, w / width);
                param.setSourceSubsampling(step, step, 0, 0);
                var source = reader.read(0, param);
                int target = Math.min(width, w);
                var image = new BufferedImage(target, Math.max(1, Math.round((float) h * target / w)),
                        BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.drawImage(source, 0, 0, target, image.getHeight(), null);
                } finally {
                    graphics.dispose();
                }
                var output = new ByteArrayOutputStream();
                ImageIO.write(image, "jpeg", output);
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        }
    }
}
