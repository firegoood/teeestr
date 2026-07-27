# Fonts

`Theme.kt` references `vazirmatn_regular`, `vazirmatn_medium` and `vazirmatn_bold`.

Vazirmatn is licensed under the SIL Open Font License 1.1 and is **not** vendored here, because
committing binary font files is out of scope for this delivery and the repository's ignore
conventions keep large binaries out of Git.

Before the first Android build, place these files in this directory:

```
app/src/main/res/font/vazirmatn_regular.ttf
app/src/main/res/font/vazirmatn_medium.ttf
app/src/main/res/font/vazirmatn_bold.ttf
```

Source: https://github.com/rastikerdar/vazirmatn (releases → `Vazirmatn-fonts.zip`)

Alternatively, use Downloadable Fonts via `GoogleFont` and adjust the `FontFamily` in
`core/designsystem/Theme.kt`. The type scale, line heights and fallback chain stay unchanged.
