package com.pafpl.qc.controller;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

final class Downloads {
    private Downloads() {}

    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    static ResponseEntity<byte[]> xlsx(byte[] body, String name) {
        String fileName = name.replaceAll("[^A-Za-z0-9._-]+", "_") + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX)
                // The name is plain ASCII already, so a plain filename="…": with a charset Spring also adds an encoded
                // "=?UTF-8?Q?…?=" form that some clients save as the file name (….xlsx_=, which Excel will not open).
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .body(body);
    }
}
