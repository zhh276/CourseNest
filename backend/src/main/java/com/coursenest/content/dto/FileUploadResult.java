package com.coursenest.content.dto;

public record FileUploadResult(
        int index,
        boolean ok,
        ContentResponse data,
        String message
) {

    public static FileUploadResult success(
            int index,
            ContentResponse data
    ) {
        return new FileUploadResult(index, true, data, null);
    }

    public static FileUploadResult failure(int index, String message) {
        return new FileUploadResult(index, false, null, message);
    }
}
