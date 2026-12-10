// Рисует 12 фигур (PNG 256×256) шрифтом Apple Symbols — для Android-версии. Плоский минималистичный стиль.
// Запуск: swift icon/make_pieces.swift <папка>
// Файлы: w_k.png, w_q.png, … b_p.png
import AppKit

let dir = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "pieces"
try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
let size: CGFloat = 256
// (имя, закрашенный глиф, контурный глиф)
let glyphs = [("k", "♚", "♔"), ("q", "♛", "♕"), ("r", "♜", "♖"), ("b", "♝", "♗"), ("n", "♞", "♘"), ("p", "♟", "♙")]
let font = NSFont(name: "Apple Symbols", size: 210)!

func line(_ g: String, fill: NSColor, stroke: NSColor? = nil, width: CGFloat = 0) -> CTLine {
    var a: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: fill]
    if let stroke { a[.strokeColor] = stroke; a[.strokeWidth] = width }
    return CTLineCreateWithAttributedString(NSAttributedString(string: g + "\u{FE0E}", attributes: a))
}

for white in [true, false] {
    for (name, solid, _) in glyphs {
        let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size), pixelsHigh: Int(size),
                                   bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                                   colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        let ctx = NSGraphicsContext.current!.cgContext

        let base = line(solid, fill: .black)
        let b = CTLineGetImageBounds(base, ctx)
        // Базовая линия так, чтобы глиф оказался по центру клетки
        let pos = CGPoint(x: (size - b.width) / 2 - b.minX, y: (size - b.height) / 2 - b.minY)
        func draw(_ l: CTLine) { ctx.textPosition = pos; CTLineDraw(l, ctx) }

        ctx.saveGState()
        // Плоский стиль: одна форма-силуэт, лёгкая мягкая тень, без лишних деталей.
        ctx.setShadow(offset: CGSize(width: 0, height: -3), blur: 8, color: NSColor.black.withAlphaComponent(0.18).cgColor)
        if white {
            draw(line(solid, fill: NSColor(white: 0.99, alpha: 1), stroke: NSColor(white: 0.25, alpha: 1), width: -2.2))
        } else {
            draw(line(solid, fill: NSColor(white: 0.11, alpha: 1)))
        }
        ctx.restoreGState()
        NSGraphicsContext.restoreGraphicsState()
        let url = URL(fileURLWithPath: "\(dir)/\(white ? "w" : "b")_\(name).png")
        try! rep.representation(using: .png, properties: [:])!.write(to: url)
    }
}
print("Фигуры: \(dir)")
