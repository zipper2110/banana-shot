"""Makes the two files of a What's new picture: whats-new-picture.py <master, 8 px for each logical px> <name> <folder>

<name>.png:    4 px for each logical px, a little soft (Gauss 1.0). The popup of 2.0.0 and older takes only the nearest
               pixel when it scales, so a file with 1 px shows broken lines on a screen that is not at 100 %.
<name>@2x.png: 2 px for each logical px, for the popup of 2.1.0 and newer and for the site.
"""
import sys
from PIL import Image, ImageFilter
m=Image.open(sys.argv[1]).convert('RGB'); w,h=m.width//8,m.height//8
m.resize((w*4,h*4),Image.BOX).filter(ImageFilter.GaussianBlur(1.0)).save(f'{sys.argv[3]}/{sys.argv[2]}.png',optimize=True)
m.resize((w*2,h*2),Image.BOX).save(f'{sys.argv[3]}/{sys.argv[2]}@2x.png',optimize=True)
