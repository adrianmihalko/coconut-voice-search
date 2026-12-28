# Makes every logo file, for the apps too, from dog.txt and coconut.txt (one letter per pixel). Run: python3 -I make.py
import math
import os
from PIL import Image
os.chdir(os.path.dirname(os.path.abspath(__file__)))
COLOURS = {
    'k': '#212121', 'o': '#f29a58', 'O': '#de7a3e', 'd': '#c86832', 'w': '#fffdfa', 'c': '#fce2c8', 'p': '#f0be92',
    't': '#72cdcb', 'T': '#3e989e', 'b': '#784428', 'B': '#5c301a', 'r': '#ec5454',  # the dog on its beanbag
    'm': '#781e2c', 's': '#f47882', 'e': '#faa082',  # mouth, tongue, cheek
    'g': '#c4ccd4', 'G': '#8c96a2', 'h': '#f0f4f8', 'n': '#3e424e', 'N': '#5c6270', 'y': '#ffc43c',  # microphone
    '0': '#3a1a1f', '1': '#ffd44d', '2': '#f9a53a', '3': '#f27a2c',  # the name
    '5': '#a0673c', '6': '#fffaf0', '7': '#7d4a2c', '8': '#bdeef0',  # its coconuts
}
YELLOW = '#ffd45e'
FONT = {
    'V': 'X.X|X.X|X.X|X.X|.X.', 'O': 'XXX|X.X|X.X|X.X|XXX', 'I': 'X|X|X|X|X', 'C': 'XXX|X..|X..|X..|XXX',
    'E': 'XXX|X..|XX.|X..|XXX', 'S': 'XXX|X..|XXX|..X|XXX', 'A': 'XXX|X.X|XXX|X.X|X.X', 'R': 'XX.|X.X|XX.|X.X|X.X',
    'H': 'X.X|X.X|XXX|X.X|X.X',
}

def picture(rows):
    im = Image.new('RGBA', (max(map(len, rows)), len(rows)))
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c in COLOURS: im.putpixel((x, y), tuple(bytes.fromhex(COLOURS[c][1:])) + (255,))
    return im

def label(text):
    """One word: white letters on a dark strip that is thicker below."""
    rows = [''] * 5
    for letter in text:
        rows = [r + '0' + part for r, part in zip(rows, FONT[letter].replace('X', '6').replace('.', '0').split('|'))]
    width = len(rows[0]) + 1
    return picture(['0' * width] + [r + '0' for r in rows] + ['0' * width] * 2)

def paste(on, im, x, y): on.alpha_composite(im, (x, y))

def save(im, zoom, *paths):
    im = im.convert('RGB').resize((im.width * zoom, im.height * zoom), Image.NEAREST)
    colours = len(im.getcolors(1 << 24))
    for path in paths:
        os.makedirs(os.path.dirname(path) or '.', exist_ok=True)
        im.quantize(colours, dither=Image.Dither.NONE).save(path, optimize=True)

dog = picture(open('dog.txt').read().split('\n'))
apps = ['../app/src/main/res', '../installer/src/main/res']

icon = Image.new('RGBA', (108, 108), YELLOW)
paste(icon, dog, (108 - dog.width) // 2, (108 - dog.height) // 2)
save(icon, 5, 'icon.png')
save(icon, 2, *(f'{app}/drawable-nodpi/icon.png' for app in apps))

# Android TV's home screen shows this one: 640 x 360
zoomed = lambda im, n: im.resize((im.width * n, im.height * n), Image.NEAREST)

def sunburst(width, height, x, y):
    """Rays from (x, y), two close yellows, in the same big pixels as the dog."""
    im = Image.new('RGBA', (width, height), YELLOW)
    light = tuple(bytes.fromhex('ffe08a')) + (255,)
    for py in range(height):
        for px in range(width):
            if int((math.atan2(py - y, px - x) / math.tau + 1) * 32) % 2: im.putpixel((px, py), light)
    return im

banner = zoomed(sunburst(160, 90, 40, 47), 4)
paste(banner, zoomed(dog, 3), 14, 50)
coconut = zoomed(picture(open('coconut.txt').read().split('\n')), 4)
words = [zoomed(label(w), 5) for w in ('VOICE', 'SEARCH')]
paste(banner, coconut, 316, 108)
x = 316 + (coconut.width - sum(w.width for w in words) - 15) // 2
for word in words:
    paste(banner, word, x, 184)
    x += word.width + 15
save(banner, 1, 'banner.png', *(f'{app}/drawable-nodpi/banner.png' for app in apps))
