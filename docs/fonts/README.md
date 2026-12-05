# Bundled fonts

## Noto Sans Arabic

`app/src/main/res/font/noto_sans_arabic.ttf` is the lyrics view's Arabic fallback. It is a subset of Noto Sans Arabic, licensed under the SIL Open Font License 1.1. The full license text is in `NotoSansArabic-OFL.txt` and packaged into builds at `app/src/main/assets/licenses/NotoSansArabic-OFL.txt`.

Source: `ofl/notosansarabic/NotoSansArabic[wdth,wght].ttf` from [google/fonts](https://github.com/google/fonts) at commit `e5ee31305efa101c2cae65f44d9642df2c8f0b4d`.

The full font is 845 KB. The subset keeps the `wght` axis (100 to 900, so every lyric weight setting works), pins `wdth` at 100, and keeps Arabic (U+0600 to U+06FF), Arabic Supplement (U+0750 to U+077F), Arabic Extended-A (U+08A0 to U+08FF), Arabic Presentation Forms-B (U+FE70 to U+FEFF), and joiners (U+200C to U+200F). Spaces, Latin text, and digits fall through to the primary or system font. Hinting is dropped. The result is 192 KB.

To rebuild it with [fontTools](https://github.com/fonttools/fonttools):

```sh
fonttools varLib.instancer 'NotoSansArabic[wdth,wght].ttf' wdth=100 -o inst.ttf
pyftsubset inst.ttf \
  --unicodes='U+0600-06FF,U+0750-077F,U+08A0-08FF,U+200C-200F,U+FE70-FEFF' \
  --layout-features='*' --no-hinting --desubroutinize --name-IDs='*' \
  --output-file=noto_sans_arabic.ttf
```

`--name-IDs='*'` keeps the copyright and license records in the font's `name` table.

Apple's SF fonts are licensed for Apple platforms only, so they are not bundled. Users who have them can load them from Settings > Lyric Display > Font. A font with its own Arabic letters, such as SF Arabic, covers Arabic lyrics too.
