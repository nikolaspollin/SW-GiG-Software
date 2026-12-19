package de.oth.swgigbackend.order;

/** Where an order was placed: by guests through the table's QR code or by service staff (US20). */
public enum OrderSource {
    QR,
    SERVICE
}
