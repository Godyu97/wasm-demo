use wasm_bindgen::prelude::*;

#[wasm_bindgen]
pub fn compress_image(input: &[u8], quality: u8, max_width: u32) -> Result<Vec<u8>, JsValue> {
    lab_core::compress_image(input, quality, max_width)
        .map_err(|error| JsValue::from_str(&error.to_string()))
}
