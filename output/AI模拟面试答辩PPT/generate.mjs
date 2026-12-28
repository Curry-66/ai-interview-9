export default async ({ slidep, fs }) => {
  const deck = await slidep.open('AI模拟面试答辩PPT.pptx');
  const { pageIndex, slideCount } = await deck.page.append({ dslFile: 'slides/12.slide' });
  console.log(JSON.stringify({ source: '12.slide', pageIndex, slideCount }));
  return { written: 1 };
};
