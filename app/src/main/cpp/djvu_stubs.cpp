// The reader only decodes DjVu. These encoder entry points are referenced by
// parts of DjVuLibre the app never calls, so they fail loudly if ever reached.
#include "config.h"
#include "IW44Image.h"
#include "DjVuText.h"
#include "GException.h"

namespace DJVU {

GP<IW44Image> IW44Image::create_encode(const GPixmap &, const GP<GBitmap>, CRCBMode)
{
  G_THROW("DjVu encoding is not supported.");
  return 0;
}

void DjVuTXT::encode(const GP<ByteStream> &) const
{
  G_THROW("DjVu encoding is not supported.");
}

}
