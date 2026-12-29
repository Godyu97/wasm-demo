import type { BufferAttribute, InstancedMesh } from "three";

// Three takes component offsets, while callers count vertices or instances.
// Preserve any queued writes until Three consumes them, including a full reset.
export function uploadSpan(attribute: BufferAttribute, first: number, count: number) {
  if (count <= 0) return;
  const width = attribute.itemSize;
  const head = Math.min(count, attribute.count - first);
  attribute.addUpdateRange(first * width, head * width);
  if (count > head) attribute.addUpdateRange(0, (count - head) * width);
  attribute.needsUpdate = true;
}

// Each batch is compacted from slot zero. A new prefix supersedes any pending
// prefix, even when the object was hidden before the renderer consumed it.
export function uploadInstances(batch: InstancedMesh) {
  if (!batch.count) return;
  batch.instanceMatrix.clearUpdateRanges();
  uploadSpan(batch.instanceMatrix, 0, batch.count);
  if (batch.instanceColor) {
    batch.instanceColor.clearUpdateRanges();
    uploadSpan(batch.instanceColor, 0, batch.count);
  }
}
