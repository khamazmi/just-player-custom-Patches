package app.template.extension.extension;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.Base64;

/**
 * Embedded copies of the original Just Player vector artwork from RES 2.zip.
 * The vectors are rasterized at 4x resolution so this class works in a DEX-only
 * Morphe extension without relying on the host app exposing its private drawable IDs.
 */
public final class OriginalIcons {

    private static final String LOCK_CLOSED_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AAAHaklEQVR42u1dS4scVRT+TnV3MtEYUPEBJptJSBBU0MRRYsxP0FUW" +
            "SjbiUgwKxuQPqMGFiXm4MaDgyjfGv+BITAQXoiZx1IUjKKISM3l2d30u+hzmTllV3T316Krqe6Donpp63Drfueeec75btwEvExWp" +
            "Y6NJxrZbROgBKE7hgbY3FJEw4bhAj6MeRw9ANsUHAAIR6cXsXwugpbv6AK5HgSHZAsAkwDwA6RYvpjiSMwDmADwO4D4AWwDcAWC9" +
            "nrIE4E8ACwC+BfAFgDMics0BIqyji5qE8lvO920kXyF5juPLBZKHSG6Lu7aXGKtX1wKSG0meIHk5otQuyR7Jvm6hbvZ3T49x5TLJ" +
            "t0huMveVNIhPu/JFvz9NcjGidFP2qGKguGAsktwbvZ9X/rLiWySPRRQfMruEESCOmyuaehDMEkneRPIjVZC5mGHWbe7GdUtpgNk5" +
            "JPmJ3nN6e4I+fItkm+THqpgbIyowTYYBaL3hU713a5IgyATdTiAifZLHATwHoAugE3c4gNCJ+W8AuKDbX7rvdgBbdVvj5AZBwjPa" +
            "vY6LyPMkWyLSnybrD5wBN83fu5b8HcmXSG4l2Ym5ZkfD1v0kv0+4Rty48NRUhagWBpK8m+Qfjk9PUv6SKn5dggv7nwtR//6ynsuU" +
            "64ckfyd5lxsGT4v1n3B8dpLyF0jucM5tJ8XxpkCSbWffHMkfU0Cwex9z2zYNyt+iCVIY43pMUT+TnHUUL2PcRwwIkrMkf0kAwe5/" +
            "meTmxoPgxN+vRSKSaIh5ieR2U36G+xkI2/WacaGqteHVRo8FTsI1o24hzvfb3/uzKj8GhAMJvcBAuUBybWMTNMf6dzvWHqf8cyTX" +
            "5lWzccaGGZLnU1wRSe4quxeU6e9MmbucOD0a7wPA2yJyXfOEzOVjvUagpemTkXsh0pbdZedHZQJgpMgDCclWSxOkz9Xy8yRRQr3m" +
            "Kb1HKwYEALg/0tZmAEBSRCTUCGNWH1700zJdAjgH4Ce12jzJE+o1FzSDjvYC08NmkoG2VZrWA4ABjXiPKr+ln+73BS1PSJ7slYhQ" +
            "r9kHcD4GAFP2nU4poxRplwxAoLWcf51eAAA9bctvjkJYwL37AP5OGAcA4OaydVLKzRxrvqJjgMSMAaLgoGASvZvyvzVle4VS0VYg" +
            "LsHLxFzQ0CRn2mYulA6Anxoy2SjIS1k9oIL1lFH5XztOSBbec9sFKD4YtLdyFF9P2zcswurGJYJFTXNs52zx7nTCNoCZCrm5luYB" +
            "M2nWD+BWbbs4Wfo1m5+qBsa8eoTkpXxrEMmHATwDYCeAjYgn2icpMynZLjGYZ8pI3rAIYB7AuyJyNvrMExWnzt8h+caIU0fqKj2S" +
            "h0muyWuckzzcjrqyDwE8odaTNiVk4oPxsMdK2Bc6NatTAPbouJLJHWX1z+bzD6nyu87YYgBUbRsFoOgWOONlV5/1dX12mUgPcMq2" +
            "DwE44wDa9Kl+1hsCAHMi8rXpouweYIp+Fsuz1iShwXXekp5bNNjIZMjtVVq/aN2+BeCxIY1oYo+wZ9pp0xpXGxVlzQPWaaiZZv1L" +
            "yL+2X6ai18c8m/29SXWwNKlELEDyhFrRht2LQQlaagSEtfUWAD/oJ2OA6GQNZIquhhLAPyJypZajLdkr2mjKKEd3nHyhbj2g8Cy+" +
            "DACopHhtuABrK91yaEHi+YAJiwfAA+AB8OIBmF5p17Xh0Vp8XWdbtGuo+FjOuQ5L09QagBTOGSiQs/UAYAX/yhjOGQAWSVaTsy3S" +
            "/5LcQPJizCtH9v0iyQ1xPnsV9xqFc86Fsy3z+dp1cDv6ZrzLOfewkn1zOdsXAMyS3AOgV/USSNXD0FE558I426kFIMI578NgpkV7" +
            "iEJthkYfwD6SO5xXozwA41q/fg7jnJPOy4WznUoAxuSc00BYwdl6AMaXYZzzMACMs/VjgJd6AnAVg4mx4743bOWIX/UaHoAxY086" +
            "y4jNY3w+2Y790saSquYCVe4BprCTWF7LgSOeZ0sdvDPGeR6ASC8INRf4BsBRDUWHTROxLLkF4GjWeZt+DBgU3wIABwF8huVpIj0s" +
            "ry9hZQhbYb2DwfTxA1YZ9WNAhrEAg9LyDQzm4x8ZoRTxJoA9ek7ly9KVL0c7C210AbxI8n0AezVB2+REO/MA3hORr5xkrvLl6Frw" +
            "AQbC4KucBnBas2RLsq4aQ+YJmYLdUYSSXHIGC09JlhUdmYuJ7K/l0sO1nRXRFLrR14I8AB4ALx4AD4CXBkdBsevvVD3I0rZKEwDo" +
            "FrAQa9FiK7906w5A3Po7tegBWH5NVaoMQIj4dTit0esxeM+27i9qJ7mjLjKuM50VAONsb0P8i8yiVtQ0sWmQmTnnVUVBY3K2TVus" +
            "A8iRc85juZoHAZx1AJ2W5WoEwCMTW65mlZxtE5SfK+ec55JlHwB4EtVfsiyL1ee+ZFn2lq18geJwTr+AWlUJSR6pzKJ9LgjOspWP" +
            "YiVn26m59XdRIOcsOfcE9yU642zrXm8KUSfOWX8yqnE/hqa/WZm7MUmBDW5UOOqX3ffixYsXL14aJv8BVLXXBYOOgIgAAAAASUVO" +
            "RK5CYII=";

    private static final String LOCK_OPEN_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AAAHb0lEQVR42u1dS68UVRD+qnvuZa4iiTGiC+4GCGzURHlIuMhPgBUL" +
            "DSYS3RkRE0H/gIouhPBwIwkmuhIfCf4FIQpEF0YDiLiAhcaoASU8ZqY/F1PFHNrunrn9mEfPqaRz753pPqe6vnPqVNWpUxfwNFKS" +
            "SWSaZCLfIkIPQHUCD5TfSESilPsCvY96Hz0AxQQfAAhEpJ3w+RIAoX7UAXA7DgzJEADTAPMAZI94McGRbALYCOAZAI8BWA3gYQBL" +
            "9ZF/AfwB4BKAHwB8DeCMiNxygIgmUUWNQvih8/takm+RPM/F00WS+0muTWrbU8KoV9UCkitIHiV5IybUFsk2yY5ekV72d1vvcekG" +
            "yQ9Izpv6SlvEp134or8/R/JqTOgm7EHJQHHBuEpyZ7w/L/ye4EOSh2OCj1icohgQR0wVTT0INhJJ3kfyMxWQqZh+o9vUjauWsgCz" +
            "Z0jyC+1zemeCvnxIskHycxXMnQEFmEX9ALTZ8KX2HY4SBBmh2glEpEPyCICXAbQAzCTdDiBybP47AC7q9ad+9hCANXrNOr5BkPKO" +
            "1tcREXmFZCginWka/YGz4Gbpe3ck/0jydZJrSM4ktDmjZutekj+ltJG0Ljw7VSaqmYEkHyX5u6PT04T/rwp+LkWF/U+FqH7fp88y" +
            "o/2I5G8kH3HN4GkZ/UcdnZ0m/Esk1zvPNtLseBMgyYbz2UaSP2eAYH0fdnmbBuGvVgcpSlA9JqjLJFc6gpdF9CMGBMmVJH9NAcH6" +
            "v0FyVe1BcOzvd2IWSdzE/IfkOhN+gf4MhHXaZpKpajy8Xeu1wHG4mqoWknS//b23qPATQHgjZRYYKBdJLqmtg+aM/q3OaE8S/nmS" +
            "S8qK2ThrQ5PkhQxVRJJbhj0LhqnvTJhbHDs9bu8DwIciclv9hMLhY20j0ND0sVhfiPGyddj+0TABsE2RJ1KcrVAdpK905Je5iRJp" +
            "mye1jzABBAB4PMZrPQAgKSISqYWxKqFvE8YFAL/oqC1z84Ta5iX1oOOzwHhZRTJQXqVuMwDobiMuT5jmdwHQ8ISUuXslItQ2Owpy" +
            "HADjZbkTykAdAQgB3J+iggDg7wr5sjb/SlkHoLw16gxAkBJwc4NkVVNWH7PDlkn9Yx9jTh4AD4AHwNMIqbIVP2ZHC8mBPExLyqrA" +
            "Dh+0TXF4iHvU4w+AOlsS2+KjftfPyrHstXYF79pWHvp5ua0kR7CqNMdGySPeTSdsAGiity9LAA/0mQVNksvUXyh7j9babGaNfgAP" +
            "Ku/GcwTgluWn6gBjWTNCyhK+MURyA4BdADYDWBGz+wXdfM60fu8AuFWx2m1meLtEN8+UMb/hKoBTAD4SkbPxdx4pOXH+GZLvD5g6" +
            "MqnUJnmA5GzCOjf8GWBqR1XZCQDbdPRkpYT067PqUZWnfzc1xqKqO3RdKaSOipqhpvP3q/BbztpiAMSvQQRU5ZWn/8BZL1v6ru/p" +
            "u8tIZoATtn0KwBkH0Lqn+tlsCABsFJFzJothzwAT9IvoZa1NQ56lOD93FX3vIOfoF43bhwAWpkj4cRA2W1pj3gW56Bowp6bmtAIw" +
            "rzIYWSyoX3y/7jRTVIY+GDdi8gB4ADwAnjwAHgBPHgAPgKcRUGOCeWeKd+oBqJgi9LKpXeqgFzr2AFQ04ukIuI3e9mXTeReL0YsH" +
            "oFzhm1DPAjgO4DS6e7VANyC4AOAFABtiz9SPnH3gZSSvpRw5Kosip4zBa1nHh/TM8B6St4fE0zXN4si9P9yYELXTArBDRE46R1Aj" +
            "ZyE23d8RkYMkL6O7R90Y9wU6mAAAAgBvqvBnAEBE2iISiQj1ipy8nRkROQlgH3oF/LwfkNPaCQB8B+CQqp52VgaCZdXpvYcAnNM2" +
            "Ig9Afjv/mKU5DpL+Yffoz+MpPoMHYADhWyrh6RxCtHtPaxvhuIIw7mvATcfUzAPAFW3DrwGeJhOAOQArnBTIxb5X4ayFaQVAHN29" +
            "oAuqLPJ5oJuhHTpxIg9ADiG+tJgyk3oPNY+/cObaNANg9vuTAHarKZpZuEm/a+i9uwGsd/wJD0DOWRAB2E9yu4i0VNANp/bcPaXK" +
            "RKRFchuAd9GLjPo1oAAAgu6JlhMk9wwQingV3TjQLCYgLJ2LOTueo5HAKwCWodrwr9v2NwA+QffI0BXH2lkA8DyApxOeqYqf6wDm" +
            "ReR63iNLk7IfYAfmCGCTXh3HyZpDb4fMb8hUrI7cLcmlzvd+S3LI61Z8uk9ktcNJzoqoxXajjwV5ADwAnjwAHgBPHgAPgCcPgAdg" +
            "sRRhOLU+x5VaKJhzVBQAy1oou9bzuJMJvXDWRS4ANBRt//rpFHrRymmhu3lHVjMjb82goAQmjqFX341TInyLyhbOvMsNgJWjF5Hv" +
            "0c3DDKEVpGou/La+66GitYKAckuWfQpgO/qXLJtUwVdSsqw4Z/cW7TtQ4aGIcaCI5MGxKdrnguCUrdwEYCe6e7TzmPxyNi21dk4B" +
            "+FhEvo2/88gBcNWRU7g1RHevdtKdvQjATUuRL7twaxUqKajjP0PT82elDyapkOFanVAc2xHvyZMnT548ecpH/wG4x3+un4joygAA" +
            "AABJRU5ErkJggg==";

    private static final String ROTATION_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AAAJkElEQVR42u2dW6wdVRnHv7V3ObQnjcSgNVSqohRBG55NvBC8FBFo" +
            "kZYAoVCqIVIVT8+DCVouD+oL6oOGGokimhgCCRViUHzxRaOWcvNCUAIEpQcQIdhWaUu7Z34+7LX0Y7nW7Jm9Z/ae2XtWMpm9z9mz" +
            "Lt9/fdf1rTVGGlSAjjEmBd4nIveJyAn2Xz0ROSwi+0XkFRF5XkT+JiLPiMjjIvKYiLxgjEm8+paJSGqMSaUt+UGw983AEfolJV5S" +
            "4ADwILAL2AK83avTAF3AtBQuBsIGBUJiiZ3Yq2fvoXII+CWwAzjF54qZA0LNwK4j8CBCWPEhwEbgsAIhxgUJcCzwm38Du4GLXJ22" +
            "3tngCDebM/7fLQkEH5CevXR5FNgOrMzTfhnFTJj4XWNMYkG4REQ+IiIni8hBEXlIRO4wxiy538VAMMb0gI0icpeIHC8iqYh08nbD" +
            "/t6oZ54QkW+KyO227o6IyFQpayVuTgN+G5mpLwJXVsgJfkk8rtgLnDsubhgn8R3B3gM8awfbszK6pz67sqMgCIdGAAGlyF25wylr" +
            "q5/MNBD/vYr4x3IQoggIG4bQCUngt/pvzwGX5dVddSf+Om/m69Lz7Pp0BBCO5LCO0gHt+xPku8B840SSN/OXAsT3iZGUAEKWTtB1" +
            "3gRcDvzJAyLGDXuA0xsDgifz9w0g/s3AE5HfJCXphFTVfaN6ZjnweStuiIilnhJJZ+m2miTzY4RdVCJqX4kgaJ2gPeTrldOlnbCT" +
            "ge9ncENPedQX1xaEDGsni6BzBZ5ZLAjCIVXPDb7Haz1yDcT5wFMZIsndt9UOBG/mD5rNC55vUIRrinDCBcB+YGdWuMGFRuzn1cC9" +
            "XrwppBeuqg0InrVTiPhl1hEJ4K1VRDZ5xmE/fyViIOjg36aJgzCk2OmWUNdiARBMgfF01HPbgKMRKy21Iu6DE7OOCoqOhTwdzWlB" +
            "FRFHnSHGZVQ/zgMORjgB4AXtNTdy5lfNCSWMcT3wrwAIPeUnzI8tbFG2vJ5UGwX78QnrafuK2XnNu8Yiiqqc+Q3ghCsC4YtUgfDJ" +
            "SkGYxKysISfcGOiD44rngFVWh3Sq6kBpCrfk0EYpXDdAMTtf4Z5AHxwX/Kh0hTxJ4tcQBAOcCDydEW86u7T260D8moHQVZZR6ukD" +
            "1/aDwHEjW0V1In5NQfhORB8AXDFS23Ukfl1AcDMbeKNVvKkXrEuBvwAr8oRAJmpqjskcXqwABMcFV2d4yVsLt1sXs6/ufXWmppX1" +
            "jwZC1inwSKHMuybM/DpxguKCyyIBO4CP5WpTVVY7mV9XnaDM0jngDx4Izjq6c6BfoMKvjZn5deEENXE/57XpOOAAsDoaFlfEP7Xu" +
            "Mr+gTlgaU6jELW++GfiHR3zX9jX+8meIhfYEcmIaQ/wICGPhZsUFt3o0PGbbuy/IAaqzlwxIHWkE8Yf0YUYGwa01A+d6HKDF0Kos" +
            "5G73wqqpuhabRPxJmKhKDM0Df/WI79rYlFXBL7wOuvvN9v9z0sDiKealKjlBTeYfBMQQwDeykNsd4YA/A2fqwTQYhEo5QbWzzWvD" +
            "1f2rLB1wXUQBY2fOuhaE3GLoNJVJofXoS8CbYiboGpvAlEZiGvtaEHIDMKey6xJPF5yV5QdsiaRr96YQhEo8Zk+kh5yyzwxSIAuR" +
            "lLxeywm56j7O3r9m63lN6dbUGTWDQPjCDIFQathC1bs9skHk7rym1LUtCMVBUPQ7xzpf7vqnvd9fxJ5tQRieEzrAGwLXyqJORQvC" +
            "mJK/WhDKF0cmdLUgtJww4yAMwxotCC0nTA8IwMqIidRpQRgDCDb2r50Dd60v6Gy0IAwDAnB3xE2+Ji+xWhBGAAH4uhcgOmrvX9UB" +
            "pQIgzFoAb7RsC5si4ScQ/TdQVHBL5ywG8LKyLXpeZnQnVNHZ3qYCR7AnVTi1BSH/ekIS2Kq0H1gTBMEmEL0cAOA14NSiALTi6P/O" +
            "MXXLutcFx2kdr19HxNBVwxJnRkE40yYu6InsdOvuEAd0jDGIyF773Z0KiL1/wPueu9jTELvGmG+JyIL0TyRE1dUVkUT6pyTeD6yz" +
            "JxQ2DgTb7zljzB9F5KfSP4HR0dLYa97+Ng0huDmwwQzgGWDFMGJoljhBjXHRS2LTHHBb1BoC3mKdr1Aa3cf1lswROzh1ijkwtjQy" +
            "toujOsDef+aZTg65W8sIME0jCDnG5BTw72x6SjAdfZmd4dsjqRMvugSiUQ+emCZxVHAs78ryA1we0Gp1DIufz/7ZssKs08AJQ44h" +
            "146YOz0x5JTy7+3mM0MJx680GYQh+557P9j6gCPhQLi0zMWGJgbwKp04bssM8HBgozFqi2VphxA1SSdU3lfVwJUZG42vLpMLmiKO" +
            "xtJHtR68wm6rD223X7Lb8Us9/6bOIIy1b6qxrRnnod1SNhfUFYSx90ltt58DHoqcf5MAH512ECbWF9Xwhz2TVIPxlD2kqPSjuOoA" +
            "wsT7oPyCHwZWetznn2hPeloIUAsuVOffrAKeD2xVcp3YWZUYmISJWiuzWHXmQi84F1vvXNZkOVxLS0x1alfGsQWHgXOazAm1dQiV" +
            "VbSC/71qKqSUDyrLqFGcUHtHUCnkU3j9qz18EA4A542imLMsqioI1ZigoOro+4FXib9w56hayO8UMVHVwlAeEEYO4DUuIqtW/jep" +
            "vcNJ5KUGN/nP5ST+2gIgDC2vG7swpEDYGkjB87/fC5zkBhwiqnf875dsAtPGQQMeZfY2fkHIOzm8F5j9ehBPAxs04Xj9C3McMb6s" +
            "nj0MXFgRCHNNX43zB7+Z/vt4fevI/34b8A4NoqpjpyKGe+ZIBSC4U152TEVSgOKED6mUPP+dkPotQ3+3ynO5quP6wHkUSUUgPEn/" +
            "JXFZqSPNSotRIKy1qRcQfpW45obH6L828IYIwaoAIY0cvdb8xDA1+Hng2xGihxR2iBhVgxATk83OT9UWjj3wb18G0ZPIrK8KhNib" +
            "VHvTcgBVyKRcA/w4oguKllFBcLpJvyjaEf/ZqSB+iAD283rggRKAGBaELVb5h8pvgHdXsbJXF27oKNv/08DjAXmcVgiCa/+twBeB" +
            "u+yO0O8Blyp/ZLqIn8ENy4FP2fwiXxb3qtQJwwT/po0bup4TdoHdHvtqgMDHBijpoiC4hDPNkV3G8Ya7OgOhQtwLwM8DYOB5yNp6" +
            "0iBsnJnZXCYQ/gy0ltPlwC3AXru+kEcsHQE2NxUEM2EwOtLfO5bYvWpadp8kIutE5AwReaeIvE1EVovIiSJygvT3XDnRc0BEzjfG" +
            "7AE6wX1YNS3/AaaM95wCz7G0AAAAAElFTkSuQmCC";

    private static Bitmap closedLockBitmap;
    private static Bitmap openLockBitmap;
    private static Bitmap rotationBitmap;

    private OriginalIcons() {
    }

    public static Drawable closedLock(Resources resources) {
        if (closedLockBitmap == null) {
            closedLockBitmap = decode(LOCK_CLOSED_PNG);
        }
        return new IconDrawable(closedLockBitmap, dp(resources, 24));
    }

    public static Drawable openLock(Resources resources) {
        if (openLockBitmap == null) {
            openLockBitmap = decode(LOCK_OPEN_PNG);
        }
        return new IconDrawable(openLockBitmap, dp(resources, 24));
    }

    public static Drawable rotation(Resources resources) {
        if (rotationBitmap == null) {
            rotationBitmap = decode(ROTATION_PNG);
        }
        return new IconDrawable(rotationBitmap, dp(resources, 24));
    }

    private static int dp(Resources resources, float value) {
        return (int) (value * resources.getDisplayMetrics().density + 0.5f);
    }

    private static Bitmap decode(String encoded) {
        byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bitmap == null) {
            throw new IllegalStateException("Unable to decode embedded player icon");
        }
        return bitmap;
    }

    private static final class IconDrawable extends Drawable {
        private final Bitmap bitmap;
        private final int size;
        private final Paint paint = new Paint(
                Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG
        );
        private int alpha = 255;
        private ColorFilter colorFilter;

        IconDrawable(Bitmap bitmap, int size) {
            this.bitmap = bitmap;
            this.size = size;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;

            paint.setAlpha(alpha);
            paint.setColorFilter(colorFilter);
            canvas.drawBitmap(bitmap, null, bounds, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = Math.max(0, Math.min(255, alpha));
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            this.colorFilter = colorFilter;
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }
    }
}
