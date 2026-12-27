package com.ironman.service;

import com.ironman.config.BadRequestException;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;

/**
 * Makes a new picture out of what a phone has sent. So it is a picture for sure, whatever its name says, and nothing else that was in
 * the file is kept, for example the place where it was taken.
 */
final class PhotoFile {
  /** The app sends at most 1,600 points. More than this could fill the memory of the server. */
  private static final int LONGEST_SIDE = 2_000;
  private static final float QUALITY = 0.82f;

  private PhotoFile() {}

  /** The picture, and how many points it is wide and high. */
  record Cleaned(byte[] jpeg, int width, int height) {}

  /** @param clear one can see through at least a part of it */
  record Logo(byte[] png, int width, int height, boolean clear) {}

  static byte[] cleaned(byte[] file) {
    return cleanedWithSize(file).jpeg();
  }

  static Cleaned cleanedWithSize(byte[] file) {
    BufferedImage read = read(file);
    try {
      return new Cleaned(jpeg(read), read.getWidth(), read.getHeight());
    } catch (IOException ex) {
      throw noPicture();
    }
  }

  /** Stays a PNG, so that one can still see through its background. */
  static Logo logo(byte[] file) {
    BufferedImage read = read(file);
    var picture = new BufferedImage(read.getWidth(), read.getHeight(), BufferedImage.TYPE_INT_ARGB);
    var canvas = picture.createGraphics();
    canvas.drawImage(read, 0, 0, null);
    canvas.dispose();
    var result = new ByteArrayOutputStream();
    try {
      ImageIO.write(picture, "png", result);
    } catch (IOException ex) {
      throw noPicture();
    }
    boolean clear = Arrays.stream(picture.getRGB(0, 0, picture.getWidth(), picture.getHeight(), null, 0, picture.getWidth())).anyMatch(point -> point >>> 24 < 128);
    return new Logo(result.toByteArray(), picture.getWidth(), picture.getHeight(), clear);
  }

  private static BufferedImage read(byte[] file) {
    try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(file))) {
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) {
        throw noPicture();
      }
      ImageReader reader = readers.next();
      try {
        String type = reader.getFormatName().toLowerCase();
        reader.setInput(input, true, true);
        if (!type.equals("jpeg") && !type.equals("png") || Math.max(reader.getWidth(0), reader.getHeight(0)) > LONGEST_SIDE) {
          throw noPicture();
        }
        return reader.read(0);
      } finally {
        reader.dispose();
      }
    } catch (IOException | RuntimeException ex) {
      throw noPicture();
    }
  }

  private static byte[] jpeg(BufferedImage read) throws IOException {
    var picture = new BufferedImage(read.getWidth(), read.getHeight(), BufferedImage.TYPE_INT_RGB);
    var canvas = picture.createGraphics();
    canvas.drawImage(read, 0, 0, Color.WHITE, null);
    canvas.dispose();
    var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    var result = new ByteArrayOutputStream();
    try (var output = ImageIO.createImageOutputStream(result)) {
      ImageWriteParam how = writer.getDefaultWriteParam();
      how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      how.setCompressionQuality(QUALITY);
      writer.setOutput(output);
      writer.write(null, new IIOImage(picture, null, null), how);
    } finally {
      writer.dispose();
    }
    return result.toByteArray();
  }

  private static BadRequestException noPicture() {
    return new BadRequestException("This is not a photo that we can read. Please take it again.");
  }
}
