package org.suixing.pocket;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.io.*;
import java.nio.charset.StandardCharsets;

class QrTest {
  public static void main(String[] args) throws Exception {
    BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    String server = input.readLine(), token = input.readLine();
    String[] rows = input.lines().toArray(String[]::new);
    int scale = 6, width = rows[0].length() * scale, height = rows.length * scale * 2;
    int[] pixels = new int[width * height];
    for (int y = 0; y < height; ++y) {
      String line = rows[y / (scale * 2)];
      for (int x = 0; x < width; ++x) {
        char block = line.charAt(x / scale);
        boolean dark = block == '█' || block == ((y / scale) % 2 == 0 ? '▀' : '▄');
        pixels[y * width + x] = dark ? 0 : 0xffffff;
      }
    }
    LuminanceSource src = new RGBLuminanceSource(width, height, pixels);
    String raw = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src))).getText();
    Model.Pairing pairing = Model.enrollment(raw);
    assert pairing != null && server.equals(pairing.origin) && token.equals(pairing.token);
  }
}
