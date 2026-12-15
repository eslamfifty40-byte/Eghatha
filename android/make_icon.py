#!/usr/bin/env python3
"""أيقونة لانشر «إغاثة» مولّدة برمجياً (PIL): خلفية حمراء داكنة متدرجة،
صليب نجدة أبيض واضح داخل دائرة، واسم «إغاثة» أسفله. 512×512 PNG."""
from PIL import Image, ImageDraw, ImageFont
import os

S = 512
img = Image.new("RGB", (S, S))
d = ImageDraw.Draw(img, "RGBA")

# خلفية متدرجة: أحمر طوارئ غامق أعلى -> أغمق أسفل
top, bottom = (185, 28, 28), (69, 10, 10)  # #B91C1C -> #450A0A
for y in range(S):
    t = y / (S - 1)
    d.line([(0, y), (S, y)],
           fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))

# إطار داخلي فاتح خفيف
d.rounded_rectangle([14, 14, S - 15, S - 15], radius=72,
                    outline=(255, 255, 255, 90), width=6)

# دائرة بيضاء + صليب نجدة أحمر (واضح حتى بمقاس صغير)
cx, cy, r = S // 2, 205, 128
d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(255, 255, 255, 255))
arm, half = 46, 88  # سمك ذراع الصليب ونصف طوله
red = (185, 28, 28, 255)
d.rectangle([cx - arm, cy - half, cx + arm, cy + half], fill=red)
d.rectangle([cx - half, cy - arm, cx + half, cy + arm], fill=red)

# اسم «إغاثة» (raqm يشكّل العربية صح)
font_path = "/usr/share/fonts/truetype/noto/NotoKufiArabic-ExtraBold.ttf"
if not os.path.exists(font_path):
    font_path = "/usr/share/fonts/truetype/noto/NotoSansArabic-Bold.ttf"
font = ImageFont.truetype(font_path, 104)
d.text((S // 2, 415), "إغاثة", font=font, fill=(255, 255, 255, 255),
       anchor="mm", direction="rtl", language="ar")

out = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "app/src/main/res/drawable/ic_launcher.png")
os.makedirs(os.path.dirname(out), exist_ok=True)
img.save(out)
print("icon:", out, img.size)
