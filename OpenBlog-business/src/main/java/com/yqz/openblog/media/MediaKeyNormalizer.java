package com.yqz.openblog.media;

import com.yqz.openblog.common.BizException;

/**
 * 站内媒体 key 归一化：兼容裸 media key（general/xxx.png）与完整媒体链接
 * （https://…/api/v1/media/files/general/xxx.png），统一入库为 key。
 * <p>
 * 项目封面、公司 logo 等实体共用，避免校验规则与报错文案随业务各自漂移。
 */
public final class MediaKeyNormalizer {

    private static final String URL_MARKER = "/api/v1/media/files/";
    private static final int MAX_KEY_LENGTH = 64;

    private MediaKeyNormalizer() {
    }

    /**
     * @param raw        原始输入，blank 返回 null
     * @param fieldLabel 报错前缀（如「封面图」「logo 」）
     */
    public static String normalizeOrThrow(String raw, String fieldLabel) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        int idx = v.indexOf(URL_MARKER);
        if (idx >= 0) {
            v = v.substring(idx + URL_MARKER.length());
            int q = v.indexOf('?');
            if (q >= 0) {
                v = v.substring(0, q);
            }
        }
        if (v.length() > MAX_KEY_LENGTH || v.contains(" ") || v.startsWith("http") || v.contains("..")) {
            throw new BizException(4002, fieldLabel + "请填写媒体库 key（如 general/xxx.png）或本站媒体链接");
        }
        return v;
    }
}
