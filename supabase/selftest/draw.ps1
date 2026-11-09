Add-Type -AssemblyName System.Drawing
$out = Join-Path $PSScriptRoot "images"

function Draw($name, $w, $h, $bg, $lines, [double]$angle = 0) {
  $bmp = New-Object System.Drawing.Bitmap $w, $h
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
  $g.Clear([System.Drawing.ColorTranslator]::FromHtml($bg))
  if ($angle -ne 0) { $g.TranslateTransform($w / 2, $h / 2); $g.RotateTransform($angle); $g.TranslateTransform(-$w / 2, -$h / 2) }
  $y = 30
  foreach ($l in $lines) {
    $font = New-Object System.Drawing.Font($l.f, [single]$l.s, [System.Drawing.FontStyle]$l.st)
    $brush = New-Object System.Drawing.SolidBrush([System.Drawing.ColorTranslator]::FromHtml($l.c))
    $rect = New-Object System.Drawing.RectangleF([single]$l.x, [single]$y, [single]($w - $l.x - 30), [single]400)
    $size = $g.MeasureString($l.t, $font, [int]($w - $l.x - 30))
    $g.DrawString($l.t, $font, $brush, $rect)
    $y += $size.Height + $l.gap
  }
  $codec = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq "image/jpeg" }
  $p = New-Object System.Drawing.Imaging.EncoderParameters 1
  $p.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter([System.Drawing.Imaging.Encoder]::Quality, [long]85)
  $bmp.Save((Join-Path $out "$name.jpg"), $codec, $p)
  $g.Dispose(); $bmp.Dispose()
}
function L($t, $s = 30, $f = "Segoe UI", $c = "#222222", $st = 0, $x = 40, $gap = 8) {
  @{ t = $t; s = $s; f = $f; c = $c; st = $st; x = $x; gap = $gap }
}

# 1-2. Deux captures d'une recette sur une application (interface, j'aime, commentaires), avec chevauchement.
$ui = "#8a8a8a"
Draw "tiramisu-1" 1080 2000 "#ffffff" @(
  (L "17:42                                  5G  82%" 26 "Segoe UI" $ui), (L "←  cuisine_de_camille" 34 "Segoe UI" "#111111" 1 40 30),
  (L "♥ 12,4 k     💬 342     ↗ Partager" 28 "Segoe UI" $ui 0 40 30),
  (L "Le vrai tiramisu italien 🇮🇹" 46 "Segoe UI" "#111111" 1 40 20),
  (L "6 parts · 25 min · repos 6 h" 30 "Segoe UI" "#555555" 0 40 30),
  (L "INGRÉDIENTS" 32 "Segoe UI" "#111111" 1 40 12),
  (L "• 500 g de mascarpone" 32), (L "• 4 œufs extra-frais" 32), (L "• 100 g de sucre en poudre" 32),
  (L "• 300 g de biscuits à la cuillère" 32), (L "• 30 cl de café fort refroidi" 32), (L "• 3 c. à s. d'amaretto (facultatif)" 32),
  (L "• 30 g de cacao amer en poudre" 32 "Segoe UI" "#222222" 0 40 30),
  (L "PRÉPARATION" 32 "Segoe UI" "#111111" 1 40 12),
  (L "1. Séparer les blancs des jaunes. Fouetter les jaunes avec le sucre jusqu'à ce que le mélange blanchisse." 32),
  (L "2. Ajouter le mascarpone et fouetter jusqu'à obtenir une crème lisse." 32)
)
Draw "tiramisu-2" 1080 2000 "#ffffff" @(
  (L "17:43                                  5G  82%" 26 "Segoe UI" $ui 0 40 30),
  (L "2. Ajouter le mascarpone et fouetter jusqu'à obtenir une crème lisse." 32),
  (L "3. Monter les blancs en neige ferme et les incorporer délicatement à la crème." 32),
  (L "4. Mélanger le café et l'amaretto. Tremper rapidement les biscuits et en tapisser le fond d'un plat." 32),
  (L "5. Couvrir de la moitié de la crème, refaire une couche de biscuits puis le reste de crème." 32),
  (L "6. Réserver au moins 6 heures au réfrigérateur. Saupoudrer de cacao juste avant de servir." 32 "Segoe UI" "#222222" 0 40 40),
  (L "Commentaires" 30 "Segoe UI" "#111111" 1 40 12),
  (L "julie.b  Trop bon, je l'ai fait hier !! 😍" 28 "Segoe UI" "#444444"),
  (L "marco_75  Il faut mettre du marsala, pas d'amaretto 😉" 28 "Segoe UI" "#444444"),
  (L "Ajouter un commentaire…" 28 "Segoe UI" $ui 0 40 10)
)

# 3. Fiche manuscrite, légèrement penchée.
Draw "manuscrit" 1200 1500 "#fdf6e3" @(
  (L "Crumble aux pommes de Mamie" 54 "Ink Free" "#1a2a6c" 1 60 30),
  (L "pour 6" 40 "Ink Free" "#1a2a6c" 0 60 20),
  (L "- 6 pommes (golden ou reinettes)" 40 "Ink Free" "#1a2a6c"),
  (L "- 150 g farine" 40 "Ink Free" "#1a2a6c"), (L "- 100 g beurre bien froid" 40 "Ink Free" "#1a2a6c"),
  (L "- 100 g cassonade" 40 "Ink Free" "#1a2a6c"), (L "- 1 c à café cannelle" 40 "Ink Free" "#1a2a6c" 0 60 30),
  (L "Couper les pommes en dés, les mettre dans le plat avec la cannelle." 40 "Ink Free" "#1a2a6c"),
  (L "Sabler farine + beurre + cassonade du bout des doigts, recouvrir les pommes." 40 "Ink Free" "#1a2a6c"),
  (L "Four 180° pendant 35-40 min. Servir tiède avec de la crème fraîche !" 40 "Ink Free" "#1a2a6c")
) -2.5

# 4. Capture sans recette : bonnes adresses de boulangeries (doit être refusée).
Draw "pas-recette" 1080 1700 "#ffffff" @(
  (L "17:31                                  5G  51%" 26 "Segoe UI" $ui 0 40 30),
  (L "Mes meilleurs flans de Paris 🍮 (thread)" 42 "Segoe UI" "#111111" 1 40 24),
  (L "1/ La Panifacture 11e (j'y vais TOUS LES JOURS), le flan est une folie" 32),
  (L "2/ Boulangerie Utopie 11e : flan vanille noire, 10/10" 32),
  (L "3/ Maison Thévenin 6e, plus cher mais incroyable" 32),
  (L "4/ Des Gâteaux et du Pain 15e, la pâte feuilletée 🤤" 32 "Segoe UI" "#222222" 0 40 30),
  (L "♥ 2 104    🔁 318    💬 97" 28 "Segoe UI" $ui)
)

# 5. Fiche en anglais.
Draw "anglais" 1200 1400 "#ffffff" @(
  (L "Easy Banana Pancakes" 52 "Georgia" "#111111" 1 60 16),
  (L "Makes 8 pancakes · 20 minutes" 32 "Georgia" "#555555" 0 60 30),
  (L "2 ripe bananas" 34 "Georgia"), (L "2 eggs" 34 "Georgia"), (L "1 cup all-purpose flour" 34 "Georgia"),
  (L "3/4 cup milk" 34 "Georgia"), (L "1 tsp baking powder" 34 "Georgia"), (L "pinch of salt" 34 "Georgia" "#222222" 0 60 30),
  (L "1. Mash the bananas, then whisk in the eggs and milk." 34 "Georgia"),
  (L "2. Stir in the flour, baking powder and salt until just combined." 34 "Georgia"),
  (L "3. Cook ladlefuls in a buttered pan, 2 minutes per side." 34 "Georgia")
)
Get-ChildItem $out | Select-Object Name, Length
