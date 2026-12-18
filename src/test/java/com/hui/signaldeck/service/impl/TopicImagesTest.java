package com.hui.signaldeck.service.impl;

import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import static org.junit.jupiter.api.Assertions.*;

class TopicImagesTest {
    @Test void onlyKnownFilesAndSupportedSources() {
        var images = new TopicImages();
        assertEquals("", images.register("https://u.thsi.cn@invalid.com/imgsrc/news/a.jpg"));
        assertEquals("", images.register("https://u.thsi.cn/imgsrc/news/../a.jpg"));
        assertNull(images.get("a.jpg", true));
        assertNull(images.get("https://other.com/b.jpg", false));
        assertEquals("https://u.thsi.cn/imgsrc/news/a.webp", images.register("http://u.thsi.cn/imgsrc/news/a.webp"));
        assertNull(images.get("a.webp", false));
    }

    @Test void preservesAspectRatioWithoutEnlargingAndRejectsInvalidBytes() throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(960, 540, BufferedImage.TYPE_INT_RGB), "png", bytes);
        var thumb = ImageIO.read(new ByteArrayInputStream(TopicImages.resize(bytes.toByteArray(), 360)));
        assertEquals(360, thumb.getWidth());
        assertEquals(203, thumb.getHeight());
        var hero = ImageIO.read(new ByteArrayInputStream(TopicImages.resize(bytes.toByteArray(), 1080)));
        assertEquals(960, hero.getWidth());
        assertEquals(540, hero.getHeight());
        assertNull(TopicImages.resize(new byte[]{1,2,3}, 360));
    }
}
