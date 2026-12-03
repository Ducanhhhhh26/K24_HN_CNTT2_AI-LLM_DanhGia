package vn.rikkei.helpdesk.ai;

import java.util.List;

/** Kết quả gợi ý phân loại, bài viết liên quan và câu trả lời nháp đã được kiểm tra. */
public record TriageResponse(
        String category,
        String priority,
        List<SuggestedArticle> articles,
        String replyDraft,
        boolean needsReview,
        String model) {

    /** Bài viết hướng dẫn hợp lệ được lấy từ cơ sở dữ liệu. */
    public record SuggestedArticle(Long id, String title) {
    }
}
