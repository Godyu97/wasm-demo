use image::{ImageReader, codecs::jpeg::JpegEncoder, imageops::FilterType};
use std::io::Cursor;
use wasm_bindgen::prelude::*;

#[wasm_bindgen]
pub fn compress_image(input: &[u8], quality: u8, max_width: u32) -> Result<Vec<u8>, JsValue> {
    let reader = ImageReader::new(Cursor::new(input))
        .with_guessed_format()
        .map_err(|_| JsValue::from_str("无法识别图片格式"))?;
    let (width, height) = reader
        .into_dimensions()
        .map_err(|_| JsValue::from_str("请使用有效的 PNG、JPEG 或 WebP 图片"))?;
    if u64::from(width) * u64::from(height) > 32_000_000 {
        return Err(JsValue::from_str("图片超过 3200 万像素，请选择较小的图片"));
    }
    let mut img = image::load_from_memory(input)
        .map_err(|_| JsValue::from_str("图片解码失败，请检查文件是否完整"))?;
    if max_width > 0 && width > max_width {
        img = img.resize(max_width, height, FilterType::Triangle);
    }
    let mut out = Vec::new();
    JpegEncoder::new_with_quality(&mut out, quality.clamp(1, 100))
        .encode_image(&img.into_rgb8())
        .map_err(|err| JsValue::from_str(&err.to_string()))?;
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::{DynamicImage, ImageFormat};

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
