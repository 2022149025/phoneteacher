package kr.dowajwo.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoneCheckTest {

    @Test fun `근거 글자가 화면에 있으면 받아들인다`() {
        assertTrue(DoneCheck.isBacked("저장 완료", "사진 저장완료 확인", ""))
    }

    @Test fun `근거가 최근 알림에 있으면 받아들인다`() {
        assertTrue(DoneCheck.isBacked("사진이 저장되었습니다.", "채팅방 고양이", "사진이 저장되었습니다"))
    }

    @Test fun `알림의 끝남 말이 근거와 같으면 표현이 달라도 받아들인다`() {
        assertTrue(DoneCheck.isBacked("저장되었습니다", "", "갤러리에 저장했어요"))
    }

    @Test fun `화면이 바뀐 것만으로는 받아들이지 않는다`() {
        // 실제로 있었던 일: 사진을 열었다 뒤로 갔을 뿐인데 다 됐다고 함
        assertFalse(DoneCheck.isBacked("사진이 저장되었습니다", "채팅방 고양이 사진 보내기", ""))
    }

    @Test fun `화면의 저장 단추 글자만으로는 받아들이지 않는다`() {
        assertFalse(DoneCheck.isBacked("저장되었습니다", "저장 공유 삭제", ""))
    }

    @Test fun `근거가 비어 있으면 받아들이지 않는다`() {
        assertFalse(DoneCheck.isBacked("", "저장되었습니다", "저장되었습니다"))
    }
}
