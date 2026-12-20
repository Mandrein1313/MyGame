# ล่ากระสือ 3D (Native Java Third-Person) - v5
- แก้อาการกระพริบเปลี่ยนสี (ชมพู/ฟ้า/ดำ) ด้วย SurfaceHolder.Callback, ล้างเฟรมด้วย drawColor และแยก Shader ของท้องฟ้า/พื้นดิน
- กันค่า HP bar เกินขอบเขตและรีเซ็ตสถานะ Paint ทุกเฟรม

- v6 แก้อาการหน้าจอกระพริบ/เห็นสีแปลกตอนเริ่มเกม หมุนจอ หรือกลับจาก background ด้วย SurfaceView แบบ opaque, ตรวจ lifecycle ของ surface ก่อน lockCanvas และไม่สร้างฉากใหม่ทุกครั้งที่ buffer เปลี่ยนขนาด
- ป้องกันการปลดล็อก Canvas ผิดจังหวะ และรีเซ็ตเวลาเฟรมหลัง surface ถูกทำลาย
- v7 แก้กรณีจอดำบนอุปกรณ์บางรุ่น: ยืนยัน surfaceReady ใน surfaceChanged และป้องกัน exception รายเฟรมไม่ให้หยุด render thread ถาวร

- v8 แก้ race condition ของ running/surfaceReady/lockCanvas ที่ทำให้จอดำหลัง resume หรือ surface ถูกแทนที่

- v9 ปลดล็อก surfaceLock รอบ lockCanvas(), สั่ง resume() ใน surfaceChanged และตั้ง LayoutParams MATCH_PARENT ให้ GameView

- v10 รีเซ็ต ColorFilter/Xfermode/Shader ทุกเฟรม, แคช Gradient ตาม w/h/horizonY และใช้ drawRGB(10,20,38) ลดอาการเปลี่ยนสีกระพริบ
