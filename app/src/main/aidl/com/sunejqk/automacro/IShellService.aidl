package com.sunejqk.automacro;

/**
 * Giao diện chạy trong tiến trình Shizuku (uid shell/root).
 * Nhờ đó app chạm được bằng InputManager.injectInputEvent (1–3 ms) thay vì
 * dispatchGesture (~30–60 ms, lại phát ACTION_CANCEL lên cử chỉ khác).
 *
 * Mọi method phải có transaction id (:1, :2…) thì AIDL mới biên dịch được,
 * và destroy() phải giữ đúng mã 16777114 để Shizuku kết thúc tiến trình.
 */
interface IShellService {
    /** Chạm tại toạ độ pixel của màn hình thật. */
    boolean tap(int x, int y, int durationMs) = 1;

    /** Vuốt từ (x1,y1) tới (x2,y2). */
    boolean swipe(int x1, int y1, int x2, int y2, int durationMs) = 2;

    /** Chạy lệnh shell, trả về stdout+stderr (rỗng nếu lỗi). */
    String exec(String command) = 3;

    /** Không có tác dụng nhưng cần đúng mã để Shizuku đóng tiến trình. */
    void destroy() = 16777114;
}
