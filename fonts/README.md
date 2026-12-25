# Bundled font

`shared/src/commonMain/composeResources/font/noto_sans_jp_{regular,medium,bold}.otf` are static instances (wght 400, 500, 700) of
Noto Sans CJK JP 2.004 (SIL Open Font License 1.1, https://github.com/notofonts/noto-cjk), subset to the characters the app's data and
source files use (about 1,100 code points). Every platform draws the same outlines instead of the system default font.

Regenerate after the catalog or UI text gains new characters:

```sh
python3 scripts/font-chars.py        # writes unicodes.txt in the working directory
nix-shell -p 'python3.withPackages(p:[p.fonttools p.brotli])' --run 'python3 scripts/build-fonts.py NotoSansCJK-VF.otf.ttc'
```

The second script writes the three files in place.
