package uz.videosifat;

/** Videoning avtomatik tahlili natijasi: yorug'lik darajalari, rang tusi va shovqin miqdori. */
final class Analysis {
    float black = 0f, white = 1f, gamma = 1f, median = 0.45f;
    float[] wb = {1f, 1f, 1f};
    float sigma = 0.004f;   // yorqinlik shovqinining standart og'ishi (0..1 shkalada)
}
