package com.ironman.service;

import com.ironman.config.BadRequestException;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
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

  static byte[] cleaned(byte[] file) {
    return cleanedWithSize(file).jpeg();
  }

  static Cleaned cleanedWithSize(byte[] file) {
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
        return new Cleaned(jpeg(reader.read(0)), reader.getWidth(0), reader.getHeight(0));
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
