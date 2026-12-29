use image::{ImageReader, codecs::jpeg::JpegEncoder, imageops::FilterType};
use std::io::Cursor;

#[derive(Debug)]
pub struct ImageError(String);

impl std::fmt::Display for ImageError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for ImageError {}

pub fn compress_image(input: &[u8], quality: u8, max_width: u32) -> Result<Vec<u8>, ImageError> {
    let reader = ImageReader::new(Cursor::new(input))
        .with_guessed_format()
        .map_err(|_| ImageError("无法识别图片格式".into()))?;
    let (width, height) = reader
        .into_dimensions()
        .map_err(|_| ImageError("请使用有效的 PNG、JPEG 或 WebP 图片".into()))?;
    if u64::from(width) * u64::from(height) > 32_000_000 {
        return Err(ImageError("图片超过 3200 万像素，请选择较小的图片".into()));
    }
    let mut img = image::load_from_memory(input)
        .map_err(|_| ImageError("图片解码失败，请检查文件是否完整".into()))?;
    if max_width > 0 && width > max_width {
        img = img.resize(max_width, height, FilterType::Triangle);
    }
    let mut out = Vec::new();
    JpegEncoder::new_with_quality(&mut out, quality.clamp(1, 100))
        .encode_image(&img.into_rgb8())
        .map_err(|err| ImageError(err.to_string()))?;
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::{DynamicImage, ImageFormat};

    #[test]
    fn invalid_and_oversized_headers_fail_before_decoding() {
        assert!(
            compress_image(b"bad", 80, 0)
                .unwrap_err()
                .to_string()
                .contains("PNG")
        );
        let mut jpeg = include_bytes!("../../../tests/media/tiles.jpg").to_vec();
        let sof = jpeg
            .windows(2)
            .position(|pair| pair == [0xff, 0xc0])
            .unwrap();
        // JPEG SOF0 contains big-endian height and width. Avoid allocating a giant bitmap.
        jpeg[sof + 5..sof + 7].copy_from_slice(&4001u16.to_be_bytes());
        jpeg[sof + 7..sof + 9].copy_from_slice(&8000u16.to_be_bytes());
        assert!(
            compress_image(&jpeg, 80, 64)
                .unwrap_err()
                .to_string()
                .contains("3200 万")
        );
    }

    #[test]
    fn quality_is_clamped() {
        let png = include_bytes!("../../../tests/media/tiles.png");
        for (value, bound) in [(0, 1), (255, 100)] {
            assert_eq!(
                compress_image(png, value, 0).unwrap(),
                compress_image(png, bound, 0).unwrap()
            );
        }
    }

    #[test]
    fn supported_formats_resize_without_upscaling() {
        for format in [ImageFormat::Png, ImageFormat::Jpeg, ImageFormat::WebP] {
            let img = if format == ImageFormat::Jpeg {
                DynamicImage::new_rgb8(32, 16)
            } else {
                DynamicImage::new_rgba8(32, 16)
            };
            let mut input = Cursor::new(Vec::new());
            img.write_to(&mut input, format).unwrap();
            for (limit, expected) in [(0, 32), (64, 32), (16, 16)] {
                let output = compress_image(input.get_ref(), 80, limit).unwrap();
                let jpg = image::load_from_memory_with_format(&output, ImageFormat::Jpeg).unwrap();
                assert_eq!((jpg.width(), jpg.height()), (expected, expected / 2));
                assert_eq!(jpg.color(), image::ColorType::Rgb8);
            }
        }
    }
}
