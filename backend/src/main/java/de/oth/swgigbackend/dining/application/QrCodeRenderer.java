package de.oth.swgigbackend.dining.application;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

/** Draws a link as a QR code PNG with the ZXing library. */
@Component
public class QrCodeRenderer {
    public byte[] png(String text, int size) {
        try {
            // A small quiet zone keeps the code readable when it is printed on a card.
            var matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
                    Map.of(EncodeHintType.MARGIN, 2));
            var out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (WriterException exception) {
            throw new IllegalStateException("The QR code could not be created.", exception);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
